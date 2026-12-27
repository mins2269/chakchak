package com.chakchak.dto;

/**
 * 다가오는 알림과 만료된 항목 한 줄.
 *
 * @param name   제목. 없으면 "폴더 · 촬영일 …"
 * @param dday   "D-3", "오늘 만료", "만료됨"
 * @param urgent 남은 날이 알림 시점 이내
 */
public record AlertItem(Long id, String name, String dday, boolean urgent) {
}
