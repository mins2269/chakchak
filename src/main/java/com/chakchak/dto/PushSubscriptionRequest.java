package com.chakchak.dto;

import jakarta.validation.constraints.NotBlank;

/** 형식은 domain(PushDevice)에서 확인한다. */
public record PushSubscriptionRequest(@NotBlank String endpoint, @NotBlank String p256dh, @NotBlank String auth) {
}
