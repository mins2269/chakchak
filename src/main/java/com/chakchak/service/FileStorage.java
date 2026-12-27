package com.chakchak.service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** 웹 공개 폴더 밖에 UUID 이름으로 파일을 저장한다. 썸네일은 그 아래 thumbs 폴더에 둔다. */
@Slf4j
@Component
public class FileStorage {

    /** 사진을 푸는 작업은 메모리를 많이 써서 동시에 이만큼만 한다. */
    static final int THUMBNAIL_PERMITS = 2;

    private final Path root;
    private final Semaphore thumbnailPermits = new Semaphore(THUMBNAIL_PERMITS, true);

    /** 시험에서 바꿔 끼운다. */
    Renderer renderer = ThumbnailRenderer::render;

    interface Renderer {
        void render(Path source, OutputStream target) throws IOException;
    }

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

    /**
     * 없으면 지금 만든다.
     *
     * @return 만들지 못하면 빈 값. 부른 쪽은 원본을 보여준다.
     */
    Optional<Resource> thumbnail(String fileName) {
        Path thumbnail = thumbnailOf(fileName);
        if (Files.exists(thumbnail)) {
            return Optional.of(new FileSystemResource(thumbnail));
        }
        thumbnailPermits.acquireUninterruptibly();
        try {
            // 기다리는 동안 다른 요청이 만들었을 수 있다.
            if (!Files.exists(thumbnail)) {
                createThumbnail(root.resolve(fileName), thumbnail);
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            log.warn("썸네일을 만들지 못해 원본을 씁니다: {} ({})", fileName, e.toString());
        } finally {
            thumbnailPermits.release();
        }
        return Files.exists(thumbnail) ? Optional.of(new FileSystemResource(thumbnail)) : Optional.empty();
    }

    private void createThumbnail(Path original, Path thumbnail) throws IOException {
        if (!Files.exists(original)) {
            return;
        }
        Files.createDirectories(thumbnail.getParent());
        // 쓰다 만 파일이 보이지 않게 임시 파일에 쓰고 옮긴다.
        Path temporary = Files.createTempFile(thumbnail.getParent(), "making-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                renderer.render(original, output);
            }
            Files.move(temporary, thumbnail, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        // 만드는 사이에 원본이 삭제됐으면 남기지 않는다.
        if (!Files.exists(original)) {
            Files.deleteIfExists(thumbnail);
        }
    }

    private Path thumbnailOf(String fileName) {
        return root.resolve("thumbs").resolve(fileName + ".jpg");
    }

    /** 원본과 썸네일을 지운다. 실패해도 예외를 던지지 않는다. 남은 파일은 로그로 알린다. */
    void delete(String fileName) {
        // 원본을 먼저 지워야, 만드는 중인 썸네일이 스스로 지워진다.
        for (Path path : List.of(root.resolve(fileName), thumbnailOf(fileName))) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                log.error("파일을 지우지 못했습니다: {}", fileName, e);
            }
        }
    }
}
