package com.chakchak.dto;

import java.time.LocalDate;

/**
 * @param alertPending  폴더에서 빼면 받지 못하게 되는 만료 알림이 있다.
 * @param expiryPending 지우면 사라지는, 아직 지나지 않은 만료일이 있다.
 */
public record ScreenshotItem(Long id, LocalDate takenOn, boolean alertPending, boolean expiryPending) {
}
