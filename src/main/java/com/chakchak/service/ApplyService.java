package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.Tag;
import com.chakchak.domain.TagNames;
import com.chakchak.domain.User;
import com.chakchak.dto.ApplyItem;
import com.chakchak.dto.ApplySummary;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 정리 적용: 정리·나중에·삭제를 한 트랜잭션에서 처리한다. */
@Service
@RequiredArgsConstructor
public class ApplyService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final TagResolver tagResolver;
    private final CategoryService categoryService;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /**
     * 하나라도 보여준 내용과 다르면 아무것도 적용하지 않는다. 같은 요청이 다시 오면 임시 저장이 없으므로 거절한다.
     *
     * @param items 결과 화면에 보여준 항목
     */
    public ApplySummary apply(Long userId, List<ApplyItem> items) {
        if (items.isEmpty() || items.size() > SortService.MAX_ITEMS
                || items.stream().map(ApplyItem::screenshotId).distinct().count() != items.size()) {
            throw new ResultChangedException();
        }
        List<String> filesToDelete = new ArrayList<>();
        ApplySummary summary = transactionTemplate.execute(status -> {
            User user = userRepository.findByIdForUpdate(userId).orElseThrow();
            // 잠금 순서를 고정하고, 임시 저장은 모두 잠근 뒤에 읽는다.
            List<Screenshot> screenshots = items.stream()
                    .sorted(Comparator.comparing(ApplyItem::screenshotId))
                    .map(item -> screenshotRepository.findForUpdate(item.screenshotId(), userId)
                            .orElseThrow(ResultChangedException::new))
                    .toList();
            Map<Long, Draft> drafts = draftRepository
                    .findAllByScreenshotIdIn(screenshots.stream().map(Screenshot::getId).toList())
                    .stream()
                    .collect(Collectors.toMap(Draft::getScreenshotId, Function.identity()));
            verify(items, screenshots, drafts);

            int organized = 0;
            int later = 0;
            List<Long> organizedIds = new ArrayList<>();
            for (Screenshot screenshot : screenshots) {
                Draft draft = drafts.get(screenshot.getId());
                switch (draft.getAction()) {
                    case ORGANIZE -> {
                        Category category = categoryService.getOwned(userId, draft.getCategory().getId());
                        screenshot.organize(category);
                        applyExpiry(screenshot, draft, category);
                        screenshot.describe(draft.getMemo(), tags(user, draft));
                        draftRepository.delete(draft);
                        organizedIds.add(screenshot.getId());
                        organized++;
                    }
                    case LATER -> {
                        screenshot.moveToLater();
                        applyExpiry(screenshot, draft, draft.getCategory());
                        // 적어 둔 태그와 메모는 남긴다.
                        screenshot.describe(draft.getMemo(), tags(user, draft));
                        draftRepository.delete(draft);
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

    /**
     * 만료일 선택은 '만료일 지정' 줄이 보이는 알림 폴더를 고른 경우에만 반영한다.
     * '나중에'로 보내도 확인한 만료일은 보관한다.
     */
    static boolean appliesExpiry(DraftAction action, Category chosen) {
        return action != DraftAction.DELETE && chosen != null && chosen.isAlertEnabled();
    }

    private void applyExpiry(Screenshot screenshot, Draft draft, Category chosen) {
        if (appliesExpiry(draft.getAction(), chosen)) {
            screenshot.applyExpiry(draft.expirySelection());
        }
    }

    private void verify(List<ApplyItem> items, List<Screenshot> screenshots, Map<Long, Draft> drafts) {
        Map<Long, Long> shownVersions = items.stream()
                .collect(Collectors.toMap(ApplyItem::screenshotId, ApplyItem::draftVersion));
        for (Screenshot screenshot : screenshots) {
            Draft draft = drafts.get(screenshot.getId());
            if (draft == null || !screenshot.isSortable()
                    || draft.versionToken() != shownVersions.get(screenshot.getId())) {
                throw new ResultChangedException();
            }
        }
        if (drafts.values().stream()
                .anyMatch(draft -> draft.getAction() == DraftAction.ORGANIZE && draft.getCategory() == null)) {
            throw new CategoryRequiredException();
        }
    }

    private List<Tag> tags(User user, Draft draft) {
        return tagResolver.resolve(user, TagNames.parse(draft.getTags()));
    }
}
