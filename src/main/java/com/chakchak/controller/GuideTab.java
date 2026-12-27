package com.chakchak.controller;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 첫 방문 안내를 보여주는 탭. 순서가 안내 순서다. */
@Getter
@RequiredArgsConstructor
public enum GuideTab {

    HOME(1, "/", "홈", "가운데 퍼키를 누르면 쌓인 스크린샷 정리를 시작해요."),
    DRAWER(5, "/", "끌어올려 보기", "탭바를 위로 올리면 최근 정리한 것과 곧 만료되는 것을 볼 수 있어요."),
    ARCHIVE(2, "/archive", "보관함", "폴더별로 모아 봐요. 폴더 안에서 ‘선택’을 누르면 여러 장을 한 번에 지우거나 뺄 수 있어요."),
    NOTIFICATIONS(3, "/notifications", "알림", "만료일이 가까운 순서로 알려 드려요. 사용하셨다면 ‘사용 완료’를 눌러 주세요."),
    SETTINGS(4, "/settings", "설정", "알림 시점과 AI 분석 동의를 바꾸고, 이 안내도 다시 볼 수 있어요.");

    /** 쿠키에 남기는 번호. 4단계 때의 기록을 그대로 읽도록 새 단계만 5를 쓴다. */
    private final int code;
    private final String path;
    private final String title;
    private final String text;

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
