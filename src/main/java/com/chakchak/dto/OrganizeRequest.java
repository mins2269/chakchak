package com.chakchak.dto;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 정리 화면의 입력.
 *
 * @param expiryDate 알림이 켜진 폴더를 골랐을 때의 날짜. 비우면 null
 */
public record OrganizeRequest(Long categoryId, String title, String memo,
                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiryDate) {
}
