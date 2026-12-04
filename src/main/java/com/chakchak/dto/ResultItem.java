package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import java.time.LocalDate;

/** @param expiry 적용할 만료일 선택을 알리는 글. 없으면 null */
public record ResultItem(Long id, LocalDate takenOn, DraftAction action, String categoryName,
                         String tags, String memo, String expiry, long version) {

    /** 정리하려는데 카테고리가 없다. */
    public boolean missingCategory() {
        return action == DraftAction.ORGANIZE && categoryName == null;
    }
}
