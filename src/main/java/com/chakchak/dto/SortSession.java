package com.chakchak.dto;

import java.util.List;

/**
 * @param startIndex   이어서 시작할 위치
 * @param draftedCount 임시 저장한 장수
 * @param targetCount  대상 전체 장수. items보다 많을 수 있다.
 */
public record SortSession(List<SortItem> items, int startIndex, int draftedCount, int targetCount) {

    /** 지정한 항목의 위치. 없으면 이어서 시작할 위치 */
    public int indexOf(Long screenshotId) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(screenshotId)) {
                return i;
            }
        }
        return startIndex;
    }
}
