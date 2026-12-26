package com.chakchak.dto;

import java.util.List;

/**
 * @param unsorted      미정리 장수
 * @param cards         홈에 떠다니는 미정리 사진(최대 3장)의 id
 * @param recentFolders 최근에 사진을 넣은 폴더
 * @param recent        최근 정리한 사진의 id
 * @param expiring      곧 만료되는 사진의 id. 만료일이 가까운 순
 */
public record HomeView(int unsorted, List<Long> cards, List<Folder> recentFolders, List<Long> recent,
                       List<Long> expiring) {
}
