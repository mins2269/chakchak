package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.dto.AlertFolder;
import com.chakchak.dto.NotificationSettings;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationSettingsService {

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final CategoryService categoryService;
    private final PushService pushService;
    private final ScreenshotRepository screenshotRepository;
    private final ApplicationEventPublisher events;

    public NotificationSettings view(Long userId) {
        List<AlertFolder> folders = categoryRepository.findAllByUserIdOrderById(userId).stream()
                .map(category -> new AlertFolder(category.getId(), category.getName(), category.isAlertEnabled()))
                .toList();
        return new NotificationSettings(userRepository.findById(userId).orElseThrow().getNotifyDays(), folders,
                pushService.page(userId));
    }

    /** @return 바꾼 폴더의 이름 */
    @Transactional
    public String changeFolderAlert(Long userId, Long categoryId, boolean enabled) {
        // 본인의 폴더가 아니면 여기서 거절한다.
        Category category = categoryService.getOwned(userId, categoryId);
        if (enabled) {
            category.enableAlert();
            // 확인해 둔 만료일은 다시 등록한 것으로 본다.
            events.publishEvent(new AlertRegisteredEvent(screenshotRepository
                    .findAllByCategoryIdAndExpiryStatus(categoryId, ExpiryStatus.CONFIRMED).stream()
                    .map(Screenshot::getId).toList()));
        } else {
            category.disableAlert();
        }
        return category.getName();
    }

    @Transactional
    public void changeNotifyDays(Long userId, int days) {
        userRepository.findById(userId).orElseThrow().changeNotifyDays(days);
    }
}
