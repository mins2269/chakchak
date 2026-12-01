package com.chakchak.dto;

import java.util.List;

/**
 * @param duplicates 이미 올려서 저장하지 않은 파일 이름
 * @param failures   "파일 이름: 실패 이유"
 */
public record UploadResult(int saved, int duplicated, int failed, List<String> duplicates, List<String> failures) {
}
