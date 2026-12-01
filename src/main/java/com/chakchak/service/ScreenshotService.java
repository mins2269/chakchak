package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.ScreenshotImage;
import com.chakchak.dto.ScreenshotSummary;
import com.chakchak.repository.ScreenshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScreenshotService {

    private final ScreenshotRepository screenshotRepository;
    private final FileStorage fileStorage;

    public ScreenshotSummary summarize(Long userId) {
        return new ScreenshotSummary(
                screenshotRepository.countByUserId(userId),
                screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.ORGANIZED),
                screenshotRepository.countByUserIdAndStatusNotAndLaterFalse(userId, ScreenshotStatus.ORGANIZED));
    }

    public ScreenshotImage findImage(Long userId, Long screenshotId) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        Resource resource = fileStorage.load(screenshot.getFilePath());
        if (!resource.exists()) {
            throw new ScreenshotNotFoundException();
        }
        return new ScreenshotImage(resource, screenshot.getContentType());
    }
}
