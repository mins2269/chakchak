package com.chakchak.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * @param title   제목. 없으면 "촬영일 …"
 * @param folder  폴더 이름. 폴더가 없으면 '나중에' 또는 '미정리'
 * @param snippet 찾은 글자와 앞뒤. 제목에서만 찾았으면 비어 있다.
 */
public record SearchItem(Long id, List<TextPart> title, String folder, List<TextPart> snippet, LocalDate takenOn) {
}
