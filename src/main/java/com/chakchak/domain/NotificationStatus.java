package com.chakchak.domain;

/** 발송 기록의 상태: 보내는 중 / 보냄 / 실패 */
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED
}
