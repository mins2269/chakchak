package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.domain.TagNames;
import com.chakchak.domain.User;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    private final TagResolver tagResolver;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /**
     * 확인을 기다리는 항목을 오래된 순으로 최대 {@value #MAX_ITEMS}장 보여준다.
     * 사용자 모드에서 적어 둔 값이 있으면 그것을 먼저 쓰고 빈 곳만 AI 제안으로 채운다. '나중에'·삭제 선택은 정리로 되돌린다.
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
            User user = userRepository.findByIdForUpdate(userId).orElseThrow();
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
                        screenshot.describe(item.memo(), tagResolver.resolve(user, item.tagNames()));
                        item.result().markApplied(now);
                        deleteDraft(draft);
                        organizedIds.add(screenshot.getId());
                        organized++;
                    }
                    case LATER -> {
                        screenshot.moveToLater();
                        applyExpiry(screenshot, item);
                        // 사용자가 직접 바꾼 태그와 메모만 남긴다. 고치지 않은 AI 태그는 제안에만 남는다.
                        List<Tag> tags = item.tagsEdited()
                                ? tagResolver.resolve(user, item.tagNames()) : new ArrayList<>(screenshot.getTags());
                        screenshot.describe(item.memo(), tags);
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
                            String title, List<String> tagNames, String memo, boolean tagsEdited,
                            ExpirySelection expiry) {
    }

    private void applyExpiry(Screenshot screenshot, Prepared item) {
        if (ApplyService.appliesExpiry(item.decision().action(), item.category())) {
            screenshot.applyExpiry(item.expiry());
        }
    }

    private Prepared prepare(Long userId, ReviewDecision decision, Screenshot screenshot, AnalysisResult result) {
        if (screenshot.getStatus() != ScreenshotStatus.REVIEW_PENDING || result == null || !result.isReusable()
                || result.versionToken() != decision.version() || decision.action() == null) {
            throw new ResultChangedException();
        }
        List<String> tagNames = TagNames.parse(decision.tags());
        String memo = Draft.normalizeMemo(decision.memo());
        Category category = null;
        if (decision.action() == DraftAction.ORGANIZE) {
            if (decision.categoryId() == null) {
                throw new CategoryRequiredException();
            }
            // 다른 사용자의 카테고리는 여기서 거절한다.
            category = categoryService.getOwned(userId, decision.categoryId());
        } else if (decision.action() == DraftAction.LATER && decision.categoryId() != null) {
            // 저장하지 않는다. 만료일 줄이 보이는 알림 폴더였는지만 확인한다.
            category = categoryService.getOwned(userId, decision.categoryId());
        }
        ExpirySelection expiry = new ExpirySelection(decision.expiryChoice(), decision.expiryDate());
        // 정리하지 않는 항목의 제목은 쓰지 않지만, 잘못된 입력은 항상 거절한다.
        String title = Screenshot.normalizeTitle(decision.title());
        return new Prepared(decision, screenshot, result, category, title, tagNames, memo,
                !sameTags(tagNames, result.tagNames()), expiry);
    }

    private static boolean sameTags(List<String> posted, List<String> suggested) {
        Set<String> a = posted.stream().map(tag -> tag.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> b = new HashSet<>(suggested.stream().map(tag -> tag.toLowerCase(Locale.ROOT)).toList());
        return a.equals(b);
    }

    private void deleteDraft(Draft draft) {
        if (draft != null) {
            draftRepository.delete(draft);
        }
    }

    private ReviewItem toItem(Screenshot screenshot, AnalysisResult result, Draft draft) {
        boolean fromDraft = draft != null;
        Category category = fromDraft && draft.getCategory() != null ? draft.getCategory() : result.getCategory();
        String tags = fromDraft && draft.getTags() != null ? draft.getTags() : result.getTags();
        String memo = fromDraft && draft.getMemo() != null ? draft.getMemo() : screenshot.getMemo();
        return new ReviewItem(screenshot.getId(), screenshot.getTakenOn(), result.versionToken(), DraftAction.ORGANIZE,
                category == null ? null : category.getId(), result.getTitle() == null ? "" : result.getTitle(),
                tags == null ? "" : tags.replace(",", ", "), memo == null ? "" : memo,
                result.getExpiryDate(), result.getEvidence(), fromDraft,
                ExpiryField.of(screenshot, result, fromDraft ? draft.getExpiryChoice() : null,
                        fromDraft ? draft.getExpiryDate() : null));
    }
}
