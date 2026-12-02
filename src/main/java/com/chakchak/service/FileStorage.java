package com.chakchak.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** 웹 공개 폴더 밖에 UUID 이름으로 파일을 저장한다. */
@Slf4j
@Component
public class FileStorage {

    private final Path root;

    public FileStorage(@Value("${app.upload-dir}") Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /** @return DB에 저장할 파일 이름 */
    String save(byte[] content, String extension) {
        String fileName = UUID.randomUUID() + "." + extension;
        try {
            Files.createDirectories(root);
            Files.write(root.resolve(fileName), content);
        } catch (IOException e) {
            delete(fileName);
            throw new UncheckedIOException("파일을 저장하지 못했습니다.", e);
        }
        return fileName;
    }

    /** OCR처럼 파일 경로가 필요한 곳에서 쓴다. */
    Path pathOf(String fileName) {
        return root.resolve(fileName);
    }

    Resource load(String fileName) {
        return new FileSystemResource(root.resolve(fileName));
    }

    /** 실패해도 예외를 던지지 않는다. 남은 파일은 로그로 알린다. */
    void delete(String fileName) {
        try {
            Files.deleteIfExists(root.resolve(fileName));
        } catch (IOException e) {
            log.error("파일을 지우지 못했습니다: {}", fileName, e);
        }
    }
}
