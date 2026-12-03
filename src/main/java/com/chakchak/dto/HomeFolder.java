package com.chakchak.dto;

/** @param lastUploaded 가장 최근에 올린 날: 오늘, 어제, N일 전 */
public record HomeFolder(Long categoryId, String name, long count, String lastUploaded) {
}
