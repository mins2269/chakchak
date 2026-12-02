package com.chakchak.analysis;

import java.time.LocalDate;
import java.util.List;

/**
 * 검증을 마친 AI 제안.
 *
 * @param categoryName 사용자의 카테고리 이름과 일치하는 것. 없으면 null('해당 없음')
 * @param expiryDate   근거 문장으로 확인된 날짜. 없으면 null
 * @param evidence     보낸 글자 안에 실제로 있는 문장. 없으면 null
 */
public record AiSuggestion(String categoryName, String title, List<String> tags,
                           LocalDate expiryDate, String evidence) {
}
