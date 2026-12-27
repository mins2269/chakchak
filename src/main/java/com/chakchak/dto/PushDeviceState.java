package com.chakchak.dto;

/**
 * @param registered  이 기기의 구독이 로그인한 계정에 있는지
 * @param deviceCount 이 계정에 등록한 기기 수
 */
public record PushDeviceState(boolean registered, long deviceCount) {
}
