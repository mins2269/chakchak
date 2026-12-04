package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryChoice;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** 한 스크린샷의 입력값 전체. 태그, 메모, 만료일의 규칙은 domain이 검사한다. */
public record DraftRequest(Long categoryId, String tags, String memo, @NotNull DraftAction action,
                           ExpiryChoice expiryChoice, LocalDate expiryDate) {
}
