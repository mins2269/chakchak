package com.chakchak.dto;

import java.util.List;

/** @param pendingCount 확인을 기다리는 전체 장수. items보다 많을 수 있다. */
public record ReviewSession(List<ReviewItem> items, int pendingCount) {
}
