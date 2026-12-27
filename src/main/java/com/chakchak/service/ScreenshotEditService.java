package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 사진 정보에서 제목, 메모, 폴더를 바로 고친다. 태그는 건드리지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional
public class ScreenshotEditService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final CategoryService categoryService;
    private final ApplicationEventPublisher events;

    /** 고칠 때는 제목이 있어야 한다. */
    public void rename(Long userId, Long screenshotId, String title) {
        lock(userId, screenshotId).rename(required(title));
    }

    public void note(Long userId, Long screenshotId, String memo) {
        lock(userId, screenshotId).note(Draft.normalizeMemo(memo));
    }

    /**
     * 폴더를 옮긴다. 미정리였으면 정리를 마친다.
     *
     * @param title 제목이 없는 사진일 때 함께 받는다.
     * @param seen  알림이 꺼진 폴더로 옮긴다고 안내한 만료일 장수
     */
    public void move(Long userId, Long screenshotId, Long targetId, String title, int seen) {
        Screenshot screenshot = lock(userId, screenshotId);
        Category target = categoryService.getOwned(userId, targetId);
        String name = screenshot.getTitle() != null ? screenshot.getTitle() : required(title);
        if (!target.isAlertEnabled()) {
            ExpiryWarning.requireSeenBeforeMoving(List.of(screenshot), seen);
        }
        screenshot.organize(target);
        screenshot.rename(name);
        if (target.isAlertEnabled()) {
            events.publishEvent(new AlertRegisteredEvent(List.of(screenshotId)));
        }
    }

    private static String required(String title) {
        String normalized = Screenshot.normalizeTitle(title);
        if (normalized == null) {
            throw new InvalidDraftException("제목을 넣어 주세요.");
        }
        return normalized;
    }

    private Screenshot lock(Long userId, Long screenshotId) {
        userRepository.findByIdForUpdate(userId).orElseThrow();
        Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        if (screenshot.getStatus() == ScreenshotStatus.ANALYZING) {
            throw new ScreenshotNotSortableException();
        }
        return screenshot;
    }
}
