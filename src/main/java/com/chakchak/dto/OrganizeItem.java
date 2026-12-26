package com.chakchak.dto;

import java.time.LocalDate;

/** 정리 화면의 사진 한 장과 미리 채울 값 */
public record OrganizeItem(Long id, LocalDate takenOn, Long categoryId, String title, String memo,
                           LocalDate expiryDate, boolean expiryPending) {
}
