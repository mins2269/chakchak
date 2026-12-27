package com.chakchak.dto;

import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpiryStatus;
import java.time.LocalDate;

/**
 * 퍼키의 제안 한 줄. '고치기'에서 바꾼 값이 있으면 그것을 먼저 보여주고, 빈 곳만 AI 제안으로 채운다.
 *
 * @param version    화면에 보여준 제안이 그대로인지 확인하는 값
 * @param categoryId 미리 고른 폴더. AI가 '해당 없음'이라고 했거나 제안한 폴더를 지웠으면 null
 * @param alert      고른 폴더의 만료 알림이 켜져 있는지. 만료일은 이때만 보이고 반영한다.
 * @param evidence   AI가 읽은 문장
 */
public record ReviewItem(Long id, LocalDate takenOn, long version, DraftAction action, Long categoryId,
                         String folder, boolean alert, String title, String memo, String evidence,
                         ExpiryField expiry) {

    public boolean later() {
        return action == DraftAction.LATER;
    }

    /**
     * '이대로 정리하기'와 함께 보낼 만료일 선택. 고른 것이 없고 확인한 적도 없으면, 목록에 보여준 AI 날짜를 등록한다.
     */
    public ExpiryChoice expiryChoice() {
        if (later() || !alert) {
            return null;
        }
        if (expiry.choice() != null) {
            return expiry.choice();
        }
        return expiry.savedStatus() == ExpiryStatus.UNCONFIRMED && expiry.aiDate() != null
                ? ExpiryChoice.REGISTER : null;
    }

    public LocalDate expiryDate() {
        if (expiryChoice() != ExpiryChoice.REGISTER) {
            return null;
        }
        return expiry.date() != null ? expiry.date() : expiry.aiDate();
    }

    /** 목록에 보여줄 만료일. 알림이 꺼진 폴더면 빈 글이다. */
    public String expiryLabel() {
        if (!alert) {
            return "";
        }
        if (expiryDate() != null) {
            return expiryDate() + " 만료";
        }
        if (expiry.choice() == null && expiry.savedStatus() == ExpiryStatus.CONFIRMED) {
            return expiry.savedDate() + " 만료";
        }
        if (expiry.choice() == ExpiryChoice.NONE || expiry.savedStatus() == ExpiryStatus.NONE) {
            return "만료일 없음";
        }
        return "만료일 확인 필요";
    }

    /** '고치기'의 날짜칸에 미리 채울 값 */
    public LocalDate dateInput() {
        if (expiry.choice() == ExpiryChoice.CHECK_LATER || expiry.choice() == ExpiryChoice.NONE) {
            return null;
        }
        return expiry.prefill();
    }
}
