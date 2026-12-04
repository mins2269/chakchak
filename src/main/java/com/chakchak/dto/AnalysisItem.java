package com.chakchak.dto;

import java.time.LocalDate;

/** @param counted 분석하면 오늘의 1인당 한도에서 한 장을 쓰는지 */
public record AnalysisItem(Long id, LocalDate takenOn, AnalysisItemState state, boolean counted) {

    public boolean selectable() {
        return state.isSelectable();
    }
}
