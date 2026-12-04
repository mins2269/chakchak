package com.chakchak.domain;

import java.time.LocalDate;

/**
 * 만료일 지정에서 누른 버튼과 날짜. 아무것도 누르지 않았으면 choice가 null이다.
 * 날짜는 '등록'에만 있다. 기간 제한은 없고, DB가 저장할 수 있는 연도만 받는다.
 */
public record ExpirySelection(ExpiryChoice choice, LocalDate date) {

    private static final int MIN_YEAR = 1000;
    private static final int MAX_YEAR = 9999;
    public static final ExpirySelection NOT_CHOSEN = new ExpirySelection(null, null);

    public ExpirySelection {
        if (choice != ExpiryChoice.REGISTER) {
            date = null;
        } else if (date == null) {
            throw new InvalidDraftException("등록할 만료일을 골라 주세요.");
        } else if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
            throw new InvalidDraftException("만료일을 확인해 주세요.");
        }
    }
}
