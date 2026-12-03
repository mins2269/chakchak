package com.chakchak.domain;

public class InvalidPushSubscriptionException extends RuntimeException {

    public InvalidPushSubscriptionException() {
        super("이 브라우저의 알림 구독 정보를 사용할 수 없습니다.");
    }
}
