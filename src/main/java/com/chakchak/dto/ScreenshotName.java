package com.chakchak.dto;

import com.chakchak.domain.Screenshot;

/** 화면에서 스크린샷을 가리키는 이름. 제목은 저장만 하고 보여주지 않는다. */
public final class ScreenshotName {

    private ScreenshotName() {
    }

    /** "폴더 · 촬영일 …". 폴더가 없으면 촬영일만 */
    public static String of(Screenshot screenshot) {
        return screenshot.getCategory() == null ? takenOn(screenshot)
                : screenshot.getCategory().getName() + " · " + takenOn(screenshot);
    }

    public static String takenOn(Screenshot screenshot) {
        return "촬영일 " + screenshot.getTakenOn();
    }
}
