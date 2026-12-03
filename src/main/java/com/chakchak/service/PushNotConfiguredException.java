package com.chakchak.service;

public class PushNotConfiguredException extends RuntimeException {

    public PushNotConfiguredException() {
        super("서버에 알림 설정이 아직 없습니다.");
    }
}
