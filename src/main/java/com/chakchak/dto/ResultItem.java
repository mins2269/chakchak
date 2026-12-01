package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import java.time.LocalDate;

public record ResultItem(Long id, LocalDate takenOn, DraftAction action, String categoryName,
                         String tags, String memo, long version) {

    /** 정리하려는데 카테고리가 없다. */
    public boolean missingCategory() {
        return action == DraftAction.ORGANIZE && categoryName == null;
    }
}
