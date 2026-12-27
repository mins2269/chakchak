package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.UploadFile;
import com.chakchak.dto.UploadResult;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 파일마다 따로 저장해, 한 장이 실패해도 나머지는 저장한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadService {

    public static final int MAX_SCREENSHOTS_PER_USER = 500;
    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;

    public UploadResult upload(Long userId, List<UploadFile> files) {
        int saved = 0;
        List<String> duplicates = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (UploadFile file : files) {
            try {
                if (store(userId, file)) {
                    saved++;
                } else {
                    duplicates.add(file.name());
                }
            } catch (UploadRejectedException e) {
                failures.add(file.name() + ": " + e.getMessage());
            } catch (IOException | RuntimeException e) {
                log.error("업로드한 파일을 저장하지 못했습니다.", e);
                failures.add(file.name() + ": 저장하지 못했습니다. 다시 시도해 주세요.");
            }
        }
        return new UploadResult(saved, duplicates.size(), failures.size(), duplicates, failures);
    }

    /** @return 저장했으면 true, 이미 올린 파일이면 false */
    private boolean store(Long userId, UploadFile file) throws IOException {
        if (file.size() > MAX_FILE_BYTES) {
            throw new UploadRejectedException("10MB를 넘습니다.");
        }
        byte[] content = file.content().getInputStream().readAllBytes();
        ImageFormat format = ImageFormat.detect(content)
                .orElseThrow(() -> new UploadRejectedException("JPEG, PNG, WEBP 이미지만 올릴 수 있습니다."));
        String hash = sha256(content);

        // 롤백(커밋 실패 포함)하면 저장한 파일도 지운다.
        List<String> writtenFiles = new ArrayList<>(1);
        try {
            boolean stored = transactionTemplate.execute(status -> {
                User user = userRepository.findByIdForUpdate(userId).orElseThrow();
                if (screenshotRepository.existsByUserIdAndFileHash(userId, hash)) {
                    return false;
                }
                if (screenshotRepository.countByUserId(userId) >= MAX_SCREENSHOTS_PER_USER) {
                    throw new UploadRejectedException(
                            "저장 한도 " + MAX_SCREENSHOTS_PER_USER + "장을 넘습니다.");
                }
                String fileName = fileStorage.save(content, format.extension);
                writtenFiles.add(fileName);
                screenshotRepository.saveAndFlush(Screenshot.upload(
                        user, fileName, format.contentType, hash, file.lastModified(), Instant.now()));
                return true;
            });
            // 저장이 끝난 뒤에 만든다. 실패해도 업로드는 성공이고, 처음 볼 때 다시 만든다.
            if (stored) {
                writtenFiles.forEach(fileStorage::thumbnail);
            }
            return stored;
        } catch (RuntimeException e) {
            writtenFiles.forEach(fileStorage::delete);
            throw e;
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
