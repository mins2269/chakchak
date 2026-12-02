package com.chakchak.analysis;

import java.time.LocalDate;
import java.util.List;

/**
 * AI에 보내는 내용. 가린 글자와 카테고리 이름 목록만 담는다. 이미지는 보내지 않는다.
 *
 * @param today 연도가 없는 날짜를 해석하는 기준
 */
public record AiRequest(String text, List<String> categories, LocalDate today) {
}
