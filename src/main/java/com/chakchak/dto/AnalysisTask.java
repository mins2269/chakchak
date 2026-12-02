package com.chakchak.dto;

/** 새로 분석할 스크린샷과 이번 요청의 식별값 */
public record AnalysisTask(Long screenshotId, String requestId) {
}
