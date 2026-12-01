package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import jakarta.validation.constraints.NotNull;

/** 한 스크린샷의 입력값 전체. 태그와 메모의 규칙은 domain이 검사한다. */
public record DraftRequest(Long categoryId, String tags, String memo, @NotNull DraftAction action) {
}
