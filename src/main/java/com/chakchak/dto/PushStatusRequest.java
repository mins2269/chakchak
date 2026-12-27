package com.chakchak.dto;

import jakarta.validation.constraints.Size;

/** @param endpoint 이 기기의 구독 주소. 구독하지 않았으면 null */
public record PushStatusRequest(@Size(max = 2048) String endpoint) {
}
