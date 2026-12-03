package com.chakchak.dto;

import java.util.List;

/**
 * @param startIndex   이어서 시작할 위치
 * @param draftedCount 임시 저장한 장수
 * @param targetCount  미정리(또는 '나중에') 전체 장수. 분석 중인 항목과 한도를 넘는 항목 때문에 items보다 많을 수 있다.
 * @param analyzingCount 그중 분석 중이라 넘겨 보지 않는 장수
 */
public record SortSession(List<SortItem> items, int startIndex, int draftedCount, int targetCount,
                          int analyzingCount) {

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
