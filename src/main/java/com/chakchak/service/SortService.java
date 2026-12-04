package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.Tag;
import com.chakchak.dto.DraftRequest;
import com.chakchak.dto.ExpiryField;
import com.chakchak.dto.ResultItem;
import com.chakchak.dto.ScreenshotName;
import com.chakchak.dto.SortItem;
import com.chakchak.dto.SortResult;
import com.chakchak.dto.SortSession;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사용자 모드 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SortService {

    public static final int MAX_ITEMS = 50;
    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final CategoryService categoryService;
    private final ScreenshotService screenshotService;
    private final ExpirySuggestions expirySuggestions;

    /**
     * 임시 저장한 항목을 먼저 담고 오래된 것으로 50장까지 채운다. 보여주는 순서는 오래된 순이다.
     *
     * @param later true면 '나중에' 폴더, false면 홈의 미정리 폴더
     */
    public SortSession open(Long userId, boolean later) {
        List<Screenshot> unorganized = screenshotService.findUnorganized(userId, later);
        // 분석 중인 항목은 끝날 때까지 바꿀 수 없어 넘겨 보는 대상에서 뺀다.
        List<Screenshot> targets = unorganized.stream().filter(Screenshot::isSortable).toList();
        Map<Long, Draft> drafts = draftRepository
                .findAllByScreenshotIdIn(targets.stream().map(Screenshot::getId).toList())
                .stream()
                .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));

        Map<Long, AnalysisResult> suggestions = expirySuggestions
                .find(userId, targets.stream().map(Screenshot::getId).toList());

        // 정렬은 순서를 유지하므로 각 묶음 안에서는 오래된 순이다.
        List<SortItem> items = targets.stream()
                .sorted(Comparator.comparing((Screenshot s) -> !drafts.containsKey(s.getId())))
                .limit(MAX_ITEMS)
                .sorted(Comparator.comparing(Screenshot::getUploadedAt).thenComparing(Screenshot::getId))
                .map(screenshot -> toItem(screenshot, drafts.get(screenshot.getId()), suggestions.get(screenshot.getId())))
                .toList();

        int startIndex = IntStream.range(0, items.size())
                .filter(i -> !items.get(i).drafted())
                .findFirst()
                .orElse(0);
        int draftedCount = (int) items.stream().filter(SortItem::drafted).count();
        return new SortSession(items, startIndex, draftedCount, unorganized.size(), unorganized.size() - targets.size());
    }

    /** 이번 묶음에서 임시 저장한 항목. 입력하지 않은 항목은 빠진다. */
    public SortResult result(Long userId, boolean later) {
        List<Long> ids = open(userId, later).items().stream()
                .filter(SortItem::drafted)
                .map(SortItem::id)
                .toList();
        Map<Long, Draft> drafts = draftRepository.findAllByScreenshotIdIn(ids).stream()
                .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));
        return new SortResult(ids.stream()
                .map(id -> toResultItem(drafts.get(id)))
                .toList());
    }

    private ResultItem toResultItem(Draft draft) {
        Screenshot screenshot = draft.getScreenshot();
        return new ResultItem(screenshot.getId(), screenshot.getTakenOn(), draft.getAction(),
                draft.getCategory() == null ? null : draft.getCategory().getName(),
                draft.getTags() == null ? "" : draft.getTags().replace(",", ", "),
                draft.getMemo() == null ? "" : draft.getMemo(),
                expiryNotice(draft),
                draft.versionToken());
    }

    private static String expiryNotice(Draft draft) {
        if (!ApplyService.appliesExpiry(draft.getAction(), draft.getCategory()) || draft.getExpiryChoice() == null) {
            return null;
        }
        if (draft.getExpiryChoice() == ExpiryChoice.NONE) {
            return "만료일 없음";
        }
        if (draft.getExpiryChoice() == ExpiryChoice.CHECK_LATER) {
            return "만료일 나중에 확인";
        }
        boolean past = draft.getExpiryDate().isBefore(LocalDate.now(Screenshot.ZONE));
        return "만료일 " + draft.getExpiryDate() + " 알림 등록" + (past ? " (지난 날짜예요.)" : "");
    }

    /** 입력값을 임시 저장한다. 남길 입력이 없으면 임시 저장을 지운다. */
    @Transactional
    public void saveDraft(Long userId, Long screenshotId, DraftRequest request) {
        Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        if (!screenshot.isSortable()) {
            throw new ScreenshotNotSortableException();
        }
        Category category = request.categoryId() == null
                ? null : categoryService.getOwned(userId, request.categoryId());

        Draft existing = draftRepository.findById(screenshotId).orElse(null);
        Draft draft = existing != null ? existing : Draft.of(screenshot);
        draft.write(category, request.tags(), request.memo(), request.action(),
                new ExpirySelection(request.expiryChoice(), request.expiryDate()), Instant.now());
        if (!draft.isEmpty()) {
            draftRepository.save(draft);
        } else if (existing != null) {
            draftRepository.delete(existing);
        }
    }

    private SortItem toItem(Screenshot screenshot, Draft draft, AnalysisResult suggestion) {
        // 폴더는 화면에서 고르는 중이라 창을 열 때 붙인다. (expiry.js)
        String name = ScreenshotName.takenOn(screenshot);
        if (draft == null) {
            // 이미 적어 둔 태그와 메모를 채워, 다시 정리할 때 사라지지 않게 한다.
            return new SortItem(screenshot.getId(), screenshot.getTakenOn(), false, null,
                    screenshot.getTags().stream().map(Tag::getName).collect(Collectors.joining(", ")),
                    screenshot.getMemo() == null ? "" : screenshot.getMemo(), DraftAction.ORGANIZE,
                    name, ExpiryField.of(screenshot, suggestion, null, null));
        }
        return new SortItem(screenshot.getId(), screenshot.getTakenOn(), true,
                draft.getCategory() == null ? null : draft.getCategory().getId(),
                draft.getTags() == null ? "" : draft.getTags().replace(",", ", "),
                draft.getMemo() == null ? "" : draft.getMemo(),
                draft.getAction(),
                name, ExpiryField.of(screenshot, suggestion, draft.getExpiryChoice(), draft.getExpiryDate()));
    }
}
