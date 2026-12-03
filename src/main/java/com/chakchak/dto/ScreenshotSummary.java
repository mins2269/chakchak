package com.chakchak.dto;

/**
 * @param unorganized 홈의 미정리 폴더 장수('나중에' 제외)
 * @param later       '나중에' 장수
 */
public record ScreenshotSummary(long total, long organized, long unorganized, long later) {
}
