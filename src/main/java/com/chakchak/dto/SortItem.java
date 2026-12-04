package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import java.time.LocalDate;

/**
 * 사용자 모드의 스크린샷 하나.
 *
 * @param name    제목. 없으면 "촬영일 …"
 * @param drafted 임시 저장한 입력이 있는지
 * @param tags    화면에 보여줄 쉼표 구분 문자열
 */
public record SortItem(Long id, LocalDate takenOn, boolean drafted, Long categoryId,
                       String tags, String memo, DraftAction action,
                       String name, ExpiryField expiry) {
}
