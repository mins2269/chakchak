package com.chakchak.dto;

/**
 * @param lastUploaded 가장 최근에 올린 날: 오늘, 어제, N일 전
 * @param coverId      대표 사진. 폴더에서 가장 최근에 올린 스크린샷
 */
public record HomeFolder(Long categoryId, String name, long count, String lastUploaded, Long coverId) {
}
