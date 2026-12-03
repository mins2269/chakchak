package com.chakchak.dto;

import java.util.List;

/** 홈에 보여줄 폴더 카드. 최대 3개 */
public record HomeFolders(List<HomeFolder> cards) {
}
