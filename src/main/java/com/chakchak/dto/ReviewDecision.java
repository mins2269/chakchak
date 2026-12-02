package com.chakchak.dto;

import com.chakchak.domain.DraftAction;

/** 최종 확인 화면에서 한 항목에 내린 결정과 입력값 */
public record ReviewDecision(Long screenshotId, long version, DraftAction action, Long categoryId,
                             String title, String tags, String memo) {
}
