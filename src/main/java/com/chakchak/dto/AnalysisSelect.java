package com.chakchak.dto;

import java.util.List;

/**
 * AI 모드의 선택 화면.
 *
 * @param analyzingCount 지금 분석 중인 장수. 선택할 수 없다.
 * @param agreed         AI 분석에 이미 동의했는지
 * @param maxItems       한 번에 보낼 수 있는 장수
 */
public record AnalysisSelect(List<AnalysisItem> items, int analyzingCount, boolean agreed, int maxItems) {
}
