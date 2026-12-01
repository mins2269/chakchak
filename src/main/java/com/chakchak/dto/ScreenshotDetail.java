package com.chakchak.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * @param categoryId 정리 완료가 아니면 null
 * @param later      '나중에' 폴더의 항목인지
 */
public record ScreenshotDetail(Long id, LocalDate takenOn, Long categoryId, String categoryName, boolean later,
                               List<String> tags, String memo) {
}
