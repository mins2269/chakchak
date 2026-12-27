package com.chakchak.controller;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 첫 방문 안내를 보여주는 탭. 순서가 안내 순서다. */
@Getter
@RequiredArgsConstructor
public enum GuideTab {

    HOME("/", "홈", "가운데 퍼키를 누르면 쌓인 스크린샷 정리를 시작해요.", "퍼키", null),
    DRAWER("/", "끌어올려 보기", "손잡이를 위로 올리면 최근 정리한 것과 곧 만료되는 것을 볼 수 있어요.", "손잡이를 위로", null),
    ARCHIVE("/archive", "보관함", "폴더별로 모아 봐요. 폴더 안에서 ‘선택’을 누르면 여러 장을 한 번에 지우거나 뺄 수 있어요.", "‘선택’", null),
    NOTIFICATIONS("/notifications", "알림", "처음에는 쿠폰 폴더가 알림 대상이에요. 다른 폴더는 알림 편집에서 골라요. 사용하면 ‘사용 완료’를 눌러요.", "쿠폰", "알림 편집"),
    SETTINGS("/settings", "설정", "알림 시점과 AI 분석 동의를 바꾸고, 이 안내도 다시 볼 수 있어요.", "알림 시점", "AI 분석 동의");

    private final String path;
    private final String title;
    private final String text;
    /** 안내 문장에서 굵게 보일 말. next는 key 뒤에 나오는 두 번째 말이며 없으면 null */
    private final String key;
    private final String next;

    /** 탭이 아니라 탭바 위 손잡이를 가리키는 안내 */
    public boolean isDrawer() {
        return this == DRAWER;
    }

    /** 말풍선 꼬리가 가리키는 탭 (1~4) */
    public int getTabNumber() {
        return switch (this) {
            case HOME, DRAWER -> 1;
            case ARCHIVE -> 2;
            case NOTIFICATIONS -> 3;
            case SETTINGS -> 4;
        };
    }

    public int getNumber() {
        return ordinal() + 1;
    }

    public boolean isLast() {
        return ordinal() == values().length - 1;
    }

    /** 다음 안내의 단계. 마지막이면 자신이다. */
    public GuideTab next() {
        return isLast() ? this : values()[ordinal() + 1];
    }
}
