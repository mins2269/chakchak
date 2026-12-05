package com.chakchak.dto;

import com.chakchak.domain.PushDevice;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 지금 쓰는 기기의 푸시 구독 주소. 서버는 이 주소로 요청하지 않고 저장한 구독과 비교만 한다. */
public record PushDeviceRequest(@NotBlank @Size(max = PushDevice.ENDPOINT_MAX_LENGTH) String endpoint) {
}
