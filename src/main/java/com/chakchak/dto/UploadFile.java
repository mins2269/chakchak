package com.chakchak.dto;

import org.springframework.core.io.InputStreamSource;

/**
 * 업로드 요청의 파일 하나.
 *
 * @param name         사용자에게 실패를 알릴 때만 쓰는 원래 파일 이름
 * @param lastModified 브라우저가 알려준 수정 시각(ms). 없으면 null
 */
public record UploadFile(String name, long size, InputStreamSource content, Long lastModified) {
}
