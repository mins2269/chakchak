package com.chakchak.dto;

import java.util.List;

/**
 * '퍼키에게 맡기기'를 눌렀을 때 실제로 분석할 수 있는 사진.
 *
 * @param requested      고른 장수
 * @param items          지금 보낼 수 있는 스크린샷 id
 * @param remainingToday 오늘 새로 분석할 수 있는 장수
 * @param maxItems       한 번에 보낼 수 있는 장수
 */
public record AnalysisPlan(int requested, List<Long> items, int remainingToday, int maxItems) {
}
