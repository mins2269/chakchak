package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 폴더 안에서 고른 사진과 상세의 한 장을 폴더에서 빼거나 지운다.
 * 본인의 것이 아니거나 없는 항목이 하나라도 있으면 아무것도 바꾸지 않는다.
 * 그사이 다른 곳으로 옮긴 본인의 항목은 건드리지 않고 건너뛴다.
 * seen은 화면에서 경고한 만료일 장수이며, 지금의 장수가 더 많으면 아무것도 바꾸지 않는다.
 */
@Service
@RequiredArgsConstructor
public class FolderSelectionService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final CategoryService categoryService;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /**
     * 사진은 지우지 않고 '나중에'로 옮긴다. 확인한 만료일은 보관한다.
     *
     * @return 옮긴 장수
     */
    public int removeFromFolder(Long userId, Long categoryId, List<Long> screenshotIds, int seen) {
        return transactionTemplate.execute(status -> {
            lockUser(userId);
            categoryService.getOwned(userId, categoryId);
            List<Screenshot> targets = owned(userId, screenshotIds).stream()
                    .filter(screenshot -> isIn(screenshot, categoryId))
                    .toList();
            ExpiryWarning.requireSeenBeforeRemoving(targets, seen);
            targets.forEach(Screenshot::moveToLater);
            return targets.size();
        });
    }

    /**
     * 상세의 '폴더에서 빼기'. 폴더에 없는 항목은 그대로 둔다.
     *
     * @return 옮겼으면 true
     */
    public boolean removeFromFolder(Long userId, Long screenshotId, int seen) {
        return transactionTemplate.execute(status -> {
            lockUser(userId);
            Screenshot screenshot = owned(userId, List.of(screenshotId)).getFirst();
            if (screenshot.getCategory() == null) {
                return false;
            }
            ExpiryWarning.requireSeenBeforeRemoving(List.of(screenshot), seen);
            screenshot.moveToLater();
            return true;
        });
    }

    /**
     * @param categoryId 고른 화면의 폴더. null이면 '나중에'
     * @return 지운 장수
     */
    public int delete(Long userId, Long categoryId, List<Long> screenshotIds, int seen) {
        List<String> filePaths = transactionTemplate.execute(status -> {
            lockUser(userId);
            if (categoryId != null) {
                categoryService.getOwned(userId, categoryId);
            }
            List<Screenshot> targets = owned(userId, screenshotIds).stream()
                    .filter(screenshot -> categoryId == null ? screenshot.isLater() : isIn(screenshot, categoryId))
                    .toList();
            ExpiryWarning.requireSeenBeforeDeleting(targets, seen);
            return targets.stream()
                    .map(screenshotRemover::remove)
                    .toList();
        });
        // 파일은 커밋한 뒤에 지운다.
        filePaths.forEach(fileStorage::delete);
        return filePaths.size();
    }

    /**
     * 고른 사진을 다른 폴더로 옮긴다. 제목, 메모, 만료일은 그대로 둔다.
     *
     * @return 옮긴 장수
     */
    public int move(Long userId, Long sourceId, Long targetId, List<Long> screenshotIds, int seen) {
        return transactionTemplate.execute(status -> {
            lockUser(userId);
            categoryService.getOwned(userId, sourceId);
            Category target = categoryService.getOwned(userId, targetId);
            List<Screenshot> targets = owned(userId, screenshotIds).stream()
                    .filter(screenshot -> isIn(screenshot, sourceId))
                    .toList();
            if (!target.isAlertEnabled()) {
                ExpiryWarning.requireSeenBeforeMoving(targets, seen);
            }
            targets.forEach(screenshot -> screenshot.organize(target));
            // 알림이 켜진 폴더로 옮기면 확인해 둔 만료일을 다시 등록한 것으로 본다.
            if (target.isAlertEnabled()) {
                events.publishEvent(new AlertRegisteredEvent(targets.stream().map(Screenshot::getId).toList()));
            }
            return targets.size();
        });
    }

    /**
     * '미정리'에서 고른 사진을 지운다. 그사이 정리했거나 분석 중인 것은 건너뛴다.
     *
     * @return 지운 장수
     */
    public int deleteUnsorted(Long userId, List<Long> screenshotIds, int seen) {
        List<String> filePaths = transactionTemplate.execute(status -> {
            lockUser(userId);
            List<Screenshot> targets = owned(userId, screenshotIds).stream()
                    .filter(screenshot -> screenshot.getStatus() != ScreenshotStatus.ORGANIZED
                            && screenshot.getStatus() != ScreenshotStatus.ANALYZING)
                    .toList();
            ExpiryWarning.requireSeenBeforeDeleting(targets, seen);
            return targets.stream().map(screenshotRemover::remove).toList();
        });
        // 파일은 커밋한 뒤에 지운다.
        filePaths.forEach(fileStorage::delete);
        return filePaths.size();
    }

    /** 폴더 삭제·정리 적용·삭제와 겹치지 않게 한다. 트랜잭션의 첫 조회여야 한다. */
    private void lockUser(Long userId) {
        userRepository.findByIdForUpdate(userId).orElseThrow();
    }

    private List<Screenshot> owned(Long userId, List<Long> screenshotIds) {
        return screenshotIds.stream().distinct().sorted()
                .map(id -> screenshotRepository.findForUpdate(id, userId)
                        .orElseThrow(ScreenshotNotFoundException::new))
                .toList();
    }

    private static boolean isIn(Screenshot screenshot, Long categoryId) {
        return screenshot.getCategory() != null && Objects.equals(screenshot.getCategory().getId(), categoryId);
    }
}
