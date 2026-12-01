package com.chakchak.domain;

/** 정리 상태 */
public enum ScreenshotStatus {
    UNORGANIZED,
    ANALYZING,
    REVIEW_PENDING,
    ANALYSIS_FAILED,
    ORGANIZED;

    /** 사용자 모드의 대상 */
    public boolean isSortable() {
        return this == UNORGANIZED || this == ANALYSIS_FAILED;
    }
}
