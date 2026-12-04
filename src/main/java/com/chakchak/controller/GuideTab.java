package com.chakchak.controller;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 첫 방문 안내를 보여주는 탭. 순서가 안내 순서다. */
@Getter
@RequiredArgsConstructor
public enum GuideTab {

    HOME("/", "홈이에요",
            "스크린샷을 올리고 '정리하기'를 누르면 분류돼요.", "최근 정리한 폴더가 카드로 보여요."),
    ARCHIVE("/archive", "보관함이에요",
            "정리한 스크린샷이 폴더별로 모여요.", "오른쪽 위 '편집'에서 폴더를 만들고 고칠 수 있어요."),
    NOTIFICATIONS("/notifications", "알림이에요",
            "쿠폰 폴더는 미리 알림을 켜 두었어요.", "만료일이 있는 스크린샷은 만료 전에 알려드려요."),
    SETTINGS("/settings", "설정이에요",
            "폴더별 알림을 켜고 끄고, 알림이 오는지 시험해 볼 수 있어요.", "이제 첫 스크린샷을 올려 볼까요?");

    private final String path;
    private final String title;
    private final String firstLine;
    private final String secondLine;

    public int getNumber() {
        return ordinal() + 1;
    }

    public boolean isLast() {
        return ordinal() == values().length - 1;
    }

    /** 다음 안내의 탭. 마지막이면 자신이다. */
    public GuideTab next() {
        return isLast() ? this : values()[ordinal() + 1];
    }
}
