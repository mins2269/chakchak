package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import java.util.List;

public record SortResult(List<ResultItem> items) {

    public boolean applicable() {
        return !items.isEmpty() && items.stream().noneMatch(ResultItem::missingCategory);
    }

    public long deleteCount() {
        return items.stream().filter(item -> item.action() == DraftAction.DELETE).count();
    }
}
