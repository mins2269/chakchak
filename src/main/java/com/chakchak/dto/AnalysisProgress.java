package com.chakchak.dto;

/** 분석 진행 상태 */
public enum AnalysisProgress {
    ANALYZING,
    REVIEW_READY,
    FAILED,
    /** 분석 중도 검토 대기도 아니다. (이미 정리했거나 되돌렸다.) */
    OTHER
}
