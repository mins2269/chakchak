package com.chakchak.dto;

import java.util.List;

/**
 * 직접 정리의 결과.
 *
 * @param left 미정리에 남은 장수
 */
public record DoneResult(List<DoneItem> items, int left) {
}
