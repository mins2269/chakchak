package com.chakchak.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * @param folder  폴더 이름. 폴더가 없으면 '나중에' 또는 '미정리'
 * @param snippet 메모나 추출 글자에서 찾은 곳과 앞뒤. 거기에 없으면 비어 있다.
 * @param tags    snippet이 없을 때 보여줄 "#태그 #태그". 태그가 없으면 비어 있다.
 */
public record SearchItem(Long id, String folder, LocalDate takenOn, List<TextPart> snippet, List<TextPart> tags) {
}
