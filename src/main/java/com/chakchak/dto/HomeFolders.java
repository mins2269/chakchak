package com.chakchak.dto;

import java.util.List;

/** @param more 카드에 보여주지 못한 폴더가 있는지 */
public record HomeFolders(List<HomeFolder> cards, boolean more) {
}
