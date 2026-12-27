package com.chakchak.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * @param categoryId 정리 완료가 아니면 null
 * @param later      '나중에' 폴더의 항목인지
 * @param tags       앞의 #를 뺀 태그 이름
 * @param name       "폴더 · 촬영일 …"
 * @param expiry     알림이 켜진 폴더가 아니거나 사용 완료면 null
 * @param used       사용 완료인지
 * @param removeWarning 폴더에서 빼기 전에 보여줄 경고. 없으면 null
 * @param deleteWarning 삭제 전에 보여줄 경고. 없으면 null
 * @param title      제목. 없으면 null
 * @param dday       알림이 켜진 폴더에서 지나지 않은 만료일까지 남은 날. 없으면 null
 * @param urgent     남은 날이 사용자의 알림 시점 이내
 * @param confirmed  확인해 둔 만료일. 없으면 null
 */
public record ScreenshotDetail(Long id, LocalDate takenOn, Long categoryId, String categoryName, boolean later,
                               List<String> tags, String memo, String name, ExpiryField expiry, boolean used,
                               String removeWarning, String deleteWarning, String title, Long dday, boolean urgent,
                               LocalDate confirmed) {
}
