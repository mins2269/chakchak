package com.chakchak.dto;

import java.util.List;

/**
 * @param tasks       새로 분석할 항목. 오래된 것부터 순서대로 처리한다.
 * @param reviewReady 기존 제안을 써서 바로 최종 확인에 올린 장수
 */
public record AnalysisRequestResult(List<AnalysisTask> tasks, int reviewReady) {
}
