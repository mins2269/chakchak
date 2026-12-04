package com.chakchak.domain;

public class InvalidNotifyDaysException extends RuntimeException {

    public InvalidNotifyDaysException() {
        super("알림 일수는 " + User.MIN_NOTIFY_DAYS + "일부터 " + User.MAX_NOTIFY_DAYS + "일까지 입력해 주세요.");
    }
}
