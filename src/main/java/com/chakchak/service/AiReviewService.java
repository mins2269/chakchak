package com.chakchak.service;

import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.ApplySummary;
import com.chakchak.dto.ExpiryField;
import com.chakchak.dto.ReviewDecision;
import com.chakchak.dto.ReviewItem;
import com.chakchak.dto.ReviewSession;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AI 모드의 최종 확인. 검토 대기 항목을 보여주고, '정리 적용'을 누르면 정리·나중에·삭제를 한 트랜잭션에서 처리한다.
 * 정리 적용 전에는 AI 제안을 스크린샷에 반영하지 않는다. 만료일은 '등록'이나 '만료일 없음'을 누른 항목만 반영한다.
 */
@Service
@RequiredArgsConstructor
public class AiReviewService {

    public static final int MAX_ITEMS = AnalysisRequestService.MAX_ITEMS;

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final AnalysisResultRepository analysisResultRepository;
    private final DraftRepository draftRepository;
    private final CategoryService categoryService;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /**
     * 확인을 기다리는 항목을 오래된 순으로 최대 {@value #MAX_ITEMS}장 보여준다.
     * '고치기'에서 바꾼 값이 있으면 그것을 먼저 쓰고 빈 곳만 AI 제안으로 채운다.
     */
    @Transactional(readOnly = true)
    public ReviewSession open(Long userId) {
        List<Screenshot> pending = screenshotRepository
                .findAllByUserIdAndStatusOrderByUploadedAtAscIdAsc(userId, ScreenshotStatus.REVIEW_PENDING);
        List<Long> ids = pending.stream().map(Screenshot::getId).toList();
        Map<Long, AnalysisResult> results = analysisResultRepository.findAllByScreenshotIdIn(ids).stream()
                .collect(Collectors.toMap(AnalysisResult::getScreenshotId, Function.identity()));
        Map<Long, Draft> drafts = draftRepository.findAllByScreenshotIdIn(ids).stream()
                .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));

        List<ReviewItem> items = pending.stream()
                .filter(screenshot -> results.get(screenshot.getId()) != null
                        && results.get(screenshot.getId()).isReusable())
                .limit(MAX_ITEMS)
                .map(screenshot -> toItem(screenshot, results.get(screenshot.getId()), drafts.get(screenshot.getId())))
                .toList();
        return new ReviewSession(items, pending.size());
    }

    /** 확인을 기다리는 본인의 한 장 */
    @Transactional(readOnly = true)
    public ReviewItem find(Long userId, Long screenshotId) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ResultChangedException::new);
        AnalysisResult result = analysisResultRepository.findById(screenshotId).orElse(null);
        if (screenshot.getStatus() != ScreenshotStatus.REVIEW_PENDING || result == null || !result.isReusable()) {
            throw new ResultChangedException();
        }
        return toItem(screenshot, result, draftRepository.findById(screenshotId).orElse(null));
    }

    /** '고치기'의 [완료]. 초안만 바꾸며 스크린샷은 '이대로 정리하기'를 눌러야 바뀐다. */
    @Transactional
    public void edit(Long userId, Long screenshotId, Long categoryId, String title, String memo, LocalDate date) {
        Screenshot screenshot = lockPending(userId, screenshotId);
        if (categoryId == null) {
            throw new InvalidDraftException("폴더를 골라 주세요.");
        }
        if (Screenshot.normalizeTitle(title) == null) {
            throw new InvalidDraftException("제목을 넣어 주세요.");
        }
        Category category = categoryService.getOwned(userId, categoryId);
        // 날짜를 비우면 AI가 읽은 날짜도 등록하지 않고 '확인 필요'에 둔다.
        ExpirySelection expiry = !category.isAlertEnabled() ? ExpirySelection.NOT_CHOSEN
                : date == null ? new ExpirySelection(ExpiryChoice.CHECK_LATER, null)
                : new ExpirySelection(ExpiryChoice.REGISTER, date);
        Draft draft = draftOf(screenshot);
        draft.edit(category, title, memo, DraftAction.ORGANIZE, expiry, Instant.now());
        draftRepository.save(draft);
    }

    /** '고치기'의 [나중에]. 적어 둔 값은 남기고, 적용할 때 미정리에 남긴다. */
    @Transactional
    public void postpone(Long userId, Long screenshotId, Long categoryId, String title, String memo) {
        Screenshot screenshot = lockPending(userId, screenshotId);
        Category category = categoryId == null ? null : categoryService.getOwned(userId, categoryId);
        Draft draft = draftOf(screenshot);
        draft.edit(category, title, memo, DraftAction.LATER, ExpirySelection.NOT_CHOSEN, Instant.now());
        draftRepository.save(draft);
    }

    private Screenshot lockPending(Long userId, Long screenshotId) {
        userRepository.findByIdForUpdate(userId).orElseThrow();
        Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                .orElseThrow(ResultChangedException::new);
        if (screenshot.getStatus() != ScreenshotStatus.REVIEW_PENDING) {
            throw new ResultChangedException();
        }
        return screenshot;
    }

    private Draft draftOf(Screenshot screenshot) {
        return draftRepository.findById(screenshot.getId()).orElseGet(() -> Draft.of(screenshot));
    }

    /**
     * 하나라도 보여준 내용과 다르면 아무것도 적용하지 않는다. 같은 요청이 다시 오면 이미 검토 대기가 아니므로 거절한다.
     *
     * @throws ResultChangedException    없는 항목, 다른 사용자의 항목, 이미 처리했거나 다시 분석한 항목
     * @throws CategoryRequiredException 정리하려는데 카테고리가 없다.
     */
    public ApplySummary apply(Long userId, List<ReviewDecision> decisions) {
        if (decisions.isEmpty() || decisions.size() > MAX_ITEMS
                || decisions.stream().map(ReviewDecision::screenshotId).distinct().count() != decisions.size()) {
            throw new ResultChangedException();
        }
        List<String> filesToDelete = new ArrayList<>();
        ApplySummary summary = transactionTemplate.execute(status -> {
            userRepository.findByIdForUpdate(userId).orElseThrow();
            // 잠금 순서를 고정한다.
            List<ReviewDecision> ordered = decisions.stream()
                    .sorted(Comparator.comparing(ReviewDecision::screenshotId)).toList();
            List<Screenshot> screenshots = ordered.stream()
                    .map(decision -> screenshotRepository.findForUpdate(decision.screenshotId(), userId)
                            .orElseThrow(ResultChangedException::new))
                    .toList();
            List<Long> ids = screenshots.stream().map(Screenshot::getId).toList();
            Map<Long, AnalysisResult> results = analysisResultRepository.findAllByScreenshotIdIn(ids).stream()
                    .collect(Collectors.toMap(AnalysisResult::getScreenshotId, Function.identity()));
            Map<Long, Draft> drafts = draftRepository.findAllByScreenshotIdIn(ids).stream()
                    .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));

            // 아무것도 바꾸기 전에 모든 항목과 입력값을 확인한다.
            List<Prepared> prepared = new ArrayList<>();
            for (int i = 0; i < ordered.size(); i++) {
                prepared.add(prepare(userId, ordered.get(i), screenshots.get(i), results.get(ids.get(i))));
            }

            Instant now = Instant.now();
            int organized = 0;
            int later = 0;
            List<Long> organizedIds = new ArrayList<>();
            for (Prepared item : prepared) {
                Screenshot screenshot = item.screenshot();
                Draft draft = drafts.get(screenshot.getId());
                switch (item.decision().action()) {
                    case ORGANIZE -> {
                        screenshot.organize(item.category());
                        applyExpiry(screenshot, item);
                        screenshot.rename(item.title());
                        // AI가 제안한 태그는 저장하지 않는다. 전부터 있던 태그는 그대로 둔다.
                        screenshot.note(item.memo());
                        item.result().markApplied(now);
                        deleteDraft(draft);
                        organizedIds.add(screenshot.getId());
                        organized++;
                    }
                    case LATER -> {
                        screenshot.moveToLater();
                        applyExpiry(screenshot, item);
                        // 직접 고친 제목만 남긴다. 고치지 않은 AI 제목은 제안에만 남는다.
                        if (item.title() != null && !item.title().equals(item.result().getTitle())) {
                            screenshot.rename(item.title());
                        }
                        screenshot.note(item.memo());
                        deleteDraft(draft);
                        later++;
                    }
                    case DELETE -> filesToDelete.add(screenshotRemover.remove(screenshot));
                }
            }
            events.publishEvent(new AlertRegisteredEvent(organizedIds));
            return new ApplySummary(organized, later, filesToDelete.size());
        });
        // 커밋에 실패하면 위에서 예외가 나므로 파일은 남는다.
        filesToDelete.forEach(fileStorage::delete);
        return summary;
    }

    private record Prepared(ReviewDecision decision, Screenshot screenshot, AnalysisResult result, Category category,
                            String title, String memo, ExpirySelection expiry) {
    }

    private void applyExpiry(Screenshot screenshot, Prepared item) {
        // 만료일 선택은 알림 폴더를 고른 경우에만 반영한다. '나중에'로 보내도 확인한 만료일은 보관한다.
        if (item.decision().action() != DraftAction.DELETE && item.category() != null
                && item.category().isAlertEnabled()) {
            screenshot.applyExpiry(item.expiry());
        }
    }

    private Prepared prepare(Long userId, ReviewDecision decision, Screenshot screenshot, AnalysisResult result) {
        if (screenshot.getStatus() != ScreenshotStatus.REVIEW_PENDING || result == null || !result.isReusable()
                || result.versionToken() != decision.version() || decision.action() == null) {
            throw new ResultChangedException();
        }
        String title = Screenshot.normalizeTitle(decision.title());
        String memo = Draft.normalizeMemo(decision.memo());
        Category category = null;
        if (decision.action() == DraftAction.ORGANIZE) {
            if (decision.categoryId() == null) {
                throw new CategoryRequiredException();
            }
            if (title == null) {
                throw new InvalidDraftException("제목을 넣어 주세요.");
            }
            // 다른 사용자의 카테고리는 여기서 거절한다.
            category = categoryService.getOwned(userId, decision.categoryId());
        } else if (decision.action() == DraftAction.LATER && decision.categoryId() != null) {
            // 저장하지 않는다. 만료일 줄이 보이는 알림 폴더였는지만 확인한다.
            category = categoryService.getOwned(userId, decision.categoryId());
        }
        ExpirySelection expiry = new ExpirySelection(decision.expiryChoice(), decision.expiryDate());
        return new Prepared(decision, screenshot, result, category, title, memo, expiry);
    }

    private void deleteDraft(Draft draft) {
        if (draft != null) {
            draftRepository.delete(draft);
        }
    }

    private ReviewItem toItem(Screenshot screenshot, AnalysisResult result, Draft draft) {
        boolean edited = draft != null;
        Category category = edited && draft.getCategory() != null ? draft.getCategory() : result.getCategory();
        String title = edited && draft.getTitle() != null ? draft.getTitle()
                : screenshot.getTitle() != null ? screenshot.getTitle() : result.getTitle();
        String memo = edited && draft.getMemo() != null ? draft.getMemo() : screenshot.getMemo();
        DraftAction action = edited && draft.getAction() == DraftAction.LATER ? DraftAction.LATER : DraftAction.ORGANIZE;
        return new ReviewItem(screenshot.getId(), screenshot.getTakenOn(), result.versionToken(), action,
                category == null ? null : category.getId(), category == null ? null : category.getName(),
                category != null && category.isAlertEnabled(), title == null ? "" : title, memo == null ? "" : memo,
                result.getEvidence(), ExpiryField.of(screenshot, result, edited ? draft.getExpiryChoice() : null,
                        edited ? draft.getExpiryDate() : null));
    }
}
