package com.chakchak.dto;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import java.time.LocalDate;

/**
 * '만료일 지정' 한 줄과 아래 창에 필요한 값.
 *
 * @param savedStatus 스크린샷에 저장된 만료일 상태
 * @param savedDate   확인한 만료일
 * @param aiDate      AI가 읽은 만료일. 못 읽었거나 동의하지 않았으면 null
 * @param evidence    AI가 읽은 문장
 * @param choice      아직 적용하지 않은 선택
 * @param date        choice가 '등록'일 때의 날짜
 */
public record ExpiryField(ExpiryStatus savedStatus, LocalDate savedDate, LocalDate aiDate, String evidence,
                          ExpiryChoice choice, LocalDate date) {

    /** @param result AI 분석 동의가 없거나 결과가 없으면 null */
    public static ExpiryField of(Screenshot screenshot, AnalysisResult result, ExpiryChoice choice, LocalDate date) {
        boolean suggested = result != null && !result.isFailure();
        return new ExpiryField(screenshot.getExpiryStatus(), screenshot.getExpiryDate(),
                suggested ? result.getExpiryDate() : null, suggested ? result.getEvidence() : null, choice, date);
    }

    public ExpiryField withChoice(ExpiryChoice newChoice, LocalDate newDate) {
        return new ExpiryField(savedStatus, savedDate, aiDate, evidence, newChoice, newDate);
    }

    /** 날짜칸에 미리 채울 값: 고른 날짜, 확인해 둔 날짜, AI가 읽은 날짜의 순서. static/js/expiry.js와 같아야 한다. */
    public LocalDate prefill() {
        if (choice == ExpiryChoice.REGISTER && date != null) {
            return date;
        }
        return savedStatus == ExpiryStatus.CONFIRMED ? savedDate : aiDate;
    }

    /** 한 줄의 오른쪽에 보여줄 글. static/js/expiry.js의 label과 같아야 한다. */
    public String label() {
        if (choice == ExpiryChoice.REGISTER && date != null) {
            return date + " 등록";
        }
        if (choice == ExpiryChoice.NONE) {
            return "만료일 없음";
        }
        if (savedStatus == ExpiryStatus.CONFIRMED) {
            return savedDate + " 등록";
        }
        if (savedStatus == ExpiryStatus.NONE) {
            return "만료일 없음";
        }
        if (choice == ExpiryChoice.CHECK_LATER) {
            return "나중에 확인";
        }
        return aiDate == null ? "" : aiDate.toString();
    }
}
