package com.chakchak.service;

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
import com.chakchak.repository.TagRepository;
import com.chakchak.repository.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 정리 적용: 정리·나중에·삭제를 한 트랜잭션에서 처리한다. */
@Service
@RequiredArgsConstructor
public class ApplyService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final TagRepository tagRepository;
    private final CategoryService categoryService;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;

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
            for (Screenshot screenshot : screenshots) {
                Draft draft = drafts.get(screenshot.getId());
                switch (draft.getAction()) {
                    case ORGANIZE -> {
                        screenshot.organize(categoryService.getOwned(userId, draft.getCategory().getId()));
                        screenshot.describe(draft.getMemo(), tags(user, draft));
                        draftRepository.delete(draft);
                        organized++;
                    }
                    case LATER -> {
                        screenshot.moveToLater();
                        // 적어 둔 태그와 메모는 남긴다.
                        screenshot.describe(draft.getMemo(), tags(user, draft));
                        draftRepository.delete(draft);
                        later++;
                    }
                    case DELETE -> filesToDelete.add(screenshotRemover.remove(screenshot));
                }
            }
            return new ApplySummary(organized, later, filesToDelete.size());
        });
        // 커밋에 실패하면 위에서 예외가 나므로 파일은 남는다.
        filesToDelete.forEach(fileStorage::delete);
        return summary;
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
        return TagNames.parse(draft.getTags()).stream()
                .map(name -> tagRepository.findByUserIdAndName(user.getId(), name)
                        .orElseGet(() -> tagRepository.saveAndFlush(Tag.create(user, name))))
                .distinct()
                .toList();
    }
}
