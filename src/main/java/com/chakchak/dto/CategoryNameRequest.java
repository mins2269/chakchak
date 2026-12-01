package com.chakchak.dto;

import jakarta.validation.constraints.NotNull;

/** 길이와 예약 이름 규칙은 domain의 Category가 검사한다. */
public record CategoryNameRequest(@NotNull String name) {
}
