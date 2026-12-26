package com.chakchak.service;

import com.chakchak.domain.Category;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 폴더 창의 '저장': 이름, 아이콘, 만료일 알림을 함께 바꾼다. 하나라도 거절되면 아무것도 바꾸지 않는다. */
@Service
@RequiredArgsConstructor
public class FolderEditService {

    private final CategoryService categoryService;
    private final NotificationSettingsService notificationSettingsService;

    @Transactional
    public void save(Long userId, Long categoryId, String name, String icon, boolean alert) {
        categoryService.rename(userId, categoryId, name);
        Category category = categoryService.getOwned(userId, categoryId);
        if (icon != null) {
            category.changeIcon(icon);
        }
        if (category.isAlertEnabled() != alert) {
            notificationSettingsService.changeFolderAlert(userId, categoryId, alert);
        }
    }
}
