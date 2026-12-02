package com.chakchak.dto;

import java.time.LocalDate;

public record AnalysisItem(Long id, LocalDate takenOn, AnalysisItemState state) {

    public boolean selectable() {
        return state.isSelectable();
    }
}
