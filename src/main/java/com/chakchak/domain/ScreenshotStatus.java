package com.chakchak.domain;

/** 정리 상태 */
public enum ScreenshotStatus {
    UNORGANIZED,
    ANALYZING,
    REVIEW_PENDING,
    ANALYSIS_FAILED,
    ORGANIZED;

    /** 사용자 모드에서 직접 정리할 수 있는 상태. 검토 대기를 직접 정리하면 AI 제안은 적용하지 않는다. */
    public boolean isSortable() {
        return this == UNORGANIZED || this == ANALYSIS_FAILED || this == REVIEW_PENDING;
    }

    /** 새 분석을 시작할 수 있는 상태 */
    public boolean canStartAnalysis() {
        return this == UNORGANIZED || this == ANALYSIS_FAILED;
    }
}
