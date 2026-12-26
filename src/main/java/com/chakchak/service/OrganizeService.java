package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.OrganizeRequest;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 정리 화면에서 한 장씩 바로 저장한다. 사용자 행을 잠가 폴더 삭제·정리 적용·삭제와 겹치지 않게 한다.
 * 태그는 화면에서 다루지 않으므로 저장해 둔 값을 건드리지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class OrganizeService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final CategoryService categoryService;
    private final ApplicationEventPublisher events;

    /** '완료': 폴더, 제목, 메모, 만료일을 저장하고 정리를 마친다. 이미 정리한 사진을 고칠 때도 쓴다. */
    public void complete(Long userId, Long screenshotId, OrganizeRequest request) {
        Screenshot screenshot = lock(userId, screenshotId);
        if (request.categoryId() == null) {
            throw new InvalidDraftException("폴더를 골라 주세요.");
        }
        String title = Screenshot.normalizeTitle(request.title());
        if (title == null) {
            throw new InvalidDraftException("제목을 넣어 주세요.");
        }
        String memo = Draft.normalizeMemo(request.memo());
        Category category = categoryService.getOwned(userId, request.categoryId());
        screenshot.organize(category);
        screenshot.rename(title);
        screenshot.note(memo);
        // 만료일 칸은 알림이 켜진 폴더에서만 보인다.
        if (category.isAlertEnabled()) {
            if (request.expiryDate() != null) {
                screenshot.confirmExpiry(request.expiryDate());
                events.publishEvent(new AlertRegisteredEvent(List.of(screenshotId)));
            } else if (screenshot.getExpiryStatus() == ExpiryStatus.CONFIRMED) {
                screenshot.clearExpiry();
            }
        }
        draftRepository.findById(screenshotId).ifPresent(draftRepository::delete);
    }

    /** '나중에': 미정리에 남긴다. 완료한 뒤에 되돌아와 누르면 미정리로 옮긴다. 적어 둔 제목과 메모는 남긴다. */
    public void later(Long userId, Long screenshotId, OrganizeRequest request) {
        Screenshot screenshot = lock(userId, screenshotId);
        String title = Screenshot.normalizeTitle(request.title());
        String memo = Draft.normalizeMemo(request.memo());
        if (screenshot.getStatus() == ScreenshotStatus.ORGANIZED) {
            screenshot.moveToLater();
        }
        if (title != null) {
            screenshot.rename(title);
        }
        if (memo != null) {
            screenshot.note(memo);
        }
        draftRepository.findById(screenshotId).ifPresent(draftRepository::delete);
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
