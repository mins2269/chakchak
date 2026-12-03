package com.chakchak.dto;

import java.time.Instant;

/** 사진이 있는 카테고리의 장수와 가장 최근 업로드 시각 */
public record FolderActivity(Long categoryId, String name, long count, Instant lastUploadedAt) {
}
