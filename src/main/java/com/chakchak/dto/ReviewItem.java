package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import java.time.LocalDate;

/**
 * AI 모드의 최종 확인 화면의 항목. 직접 적어 둔 값이 있으면 그것을 먼저 보여주고, 빈 곳만 AI 제안으로 채운다.
 *
 * @param version       화면에 보여준 제안이 그대로인지 확인하는 값
 * @param categoryId    미리 고른 카테고리. AI가 '해당 없음'이라고 했거나 제안한 카테고리를 지웠으면 null
 * @param tags          쉼표로 구분한 문자열
 * @param expiryDate    AI가 읽은 만료일. 정리 적용 때 반영하지 않는다.
 * @param fromDraft     사용자 모드에서 적어 둔 값을 먼저 보여주는 항목인지
 */
public record ReviewItem(Long id, LocalDate takenOn, long version, DraftAction action, Long categoryId,
                         String title, String tags, String memo, LocalDate expiryDate, String evidence,
                         boolean fromDraft) {

    /** 사용자가 보낸 값으로 바꾼 사본. 오류가 나서 화면을 다시 보여줄 때 쓴다. */
    public ReviewItem withInput(DraftAction newAction, Long newCategoryId, String newTitle, String newTags,
                                String newMemo) {
        return new ReviewItem(id, takenOn, version, newAction, newCategoryId, newTitle, newTags, newMemo,
                expiryDate, evidence, fromDraft);
    }
}
