package com.chakchak.dto;

import java.util.List;

/**
 * @param searched     검색했는지. 검색어가 짧으면 false이며 입력 전 안내를 보여준다.
 * @param tooMany      결과가 더 있어 앞의 것만 담았다.
 * @param textExcluded AI 분석에 동의하지 않아 사진 속 글자는 찾지 않았다.
 */
public record SearchResult(boolean searched, List<SearchItem> items, boolean tooMany, boolean textExcluded) {

    public static SearchResult notSearched() {
        return new SearchResult(false, List.of(), false, false);
    }
}
