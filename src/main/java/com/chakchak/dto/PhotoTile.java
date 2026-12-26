package com.chakchak.dto;

import java.time.LocalDate;

/**
 * 사진 목록의 한 칸.
 *
 * @param analyzing     AI 분석 중이라 고르거나 정리할 수 없다.
 * @param expiryPending 지우면 사라지는, 아직 지나지 않은 만료일이 있다.
 */
public record PhotoTile(Long id, LocalDate takenOn, boolean analyzing, boolean expiryPending) {
}
