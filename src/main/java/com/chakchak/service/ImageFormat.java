package com.chakchak.service;

import java.util.Arrays;
import java.util.Optional;

/** 허용하는 이미지 형식. 파일 이름이나 브라우저가 보낸 형식이 아니라 파일 앞부분의 내용으로 판단한다. */
enum ImageFormat {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    WEBP("image/webp", "webp");

    private static final byte[] JPEG_HEADER = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_HEADER = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP_VP8 = {'W', 'E', 'B', 'P', 'V', 'P', '8'};

    final String contentType;
    final String extension;

    ImageFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    static Optional<ImageFormat> detect(byte[] content) {
        if (matches(content, 0, JPEG_HEADER)) {
            return Optional.of(JPEG);
        }
        if (matches(content, 0, PNG_HEADER)) {
            return Optional.of(PNG);
        }
        // RIFF, 크기 4바이트, WEBP, 청크 이름(VP8 / VP8L / VP8X)
        if (matches(content, 0, RIFF) && matches(content, 8, WEBP_VP8)) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    private static boolean matches(byte[] content, int offset, byte[] expected) {
        return content.length >= offset + expected.length
                && Arrays.equals(content, offset, offset + expected.length, expected, 0, expected.length);
    }
}
