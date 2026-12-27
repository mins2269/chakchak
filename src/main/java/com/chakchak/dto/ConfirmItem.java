package com.chakchak.dto;

import java.time.LocalDate;

/**
 * 확인 필요 한 줄. 누르면 뜨는 만료일 창의 값을 함께 둔다.
 *
 * @param name      제목. 없으면 "폴더 · 촬영일 …"
 * @param sheetName 만료일 창에 보여줄 "폴더 · 촬영일 …"
 * @param aiDate    AI가 읽은 만료일. 못 읽었거나 동의하지 않았으면 null
 */
public record ConfirmItem(Long id, String name, String sheetName, LocalDate aiDate, String evidence) {
}
