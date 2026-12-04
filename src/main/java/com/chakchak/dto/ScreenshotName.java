package com.chakchak.dto;

import com.chakchak.domain.Screenshot;

public final class ScreenshotName {

    private ScreenshotName() {
    }

    /** 화면에 보여줄 이름. 제목이 없으면 촬영일을 대신 보여준다. */
    public static String of(Screenshot screenshot) {
        return screenshot.getTitle() == null ? "촬영일 " + screenshot.getTakenOn() : screenshot.getTitle();
    }
}
