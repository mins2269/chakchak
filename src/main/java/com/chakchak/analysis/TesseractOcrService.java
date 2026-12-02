package com.chakchak.analysis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 서버에 설치한 Tesseract로 글자를 읽는다. 읽은 글자는 로그에 남기지 않는다. */
@Component
public class TesseractOcrService implements OcrService {

    private final String executable;
    private final String languages;
    private final Duration timeout;

    public TesseractOcrService(@Value("${app.ocr.tesseract-path}") String executable,
                               @Value("${app.ocr.languages:kor+eng}") String languages,
                               @Value("${app.ocr.timeout:30s}") Duration timeout) {
        this.executable = executable;
        this.languages = languages;
        this.timeout = timeout;
    }

    @Override
    public String extract(Path image) {
        if (!Files.isReadable(image)) {
            throw new OcrException("이미지 파일을 읽을 수 없습니다.");
        }
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(executable, image.toAbsolutePath().toString(),
                    "stdout", "-l", languages);
            builder.environment().put("OMP_THREAD_LIMIT", "1");
            // 오류 출력은 쓰지 않는다.
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            process = builder.start();
            Process running = process;
            CompletableFuture<byte[]> output = CompletableFuture.supplyAsync(() -> {
                try {
                    return running.getInputStream().readAllBytes();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            byte[] bytes = output.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS) || process.exitValue() != 0) {
                throw new OcrException("글자를 읽지 못했습니다.");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (TimeoutException e) {
            throw new OcrException("글자를 읽는 시간이 너무 오래 걸렸습니다.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OcrException("글자 읽기가 중단되었습니다.");
        } catch (IOException | ExecutionException e) {
            throw new OcrException("글자를 읽지 못했습니다.", e);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
