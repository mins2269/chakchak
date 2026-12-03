package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.FolderActivity;
import com.chakchak.dto.HomeFolder;
import com.chakchak.dto.HomeFolders;
import com.chakchak.dto.ScreenshotImage;
import com.chakchak.dto.ScreenshotSummary;
import com.chakchak.repository.ScreenshotRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScreenshotService {

    private static final int HOME_FOLDER_COUNT = 3;

    private final ScreenshotRepository screenshotRepository;
    private final FileStorage fileStorage;

    public ScreenshotSummary summarize(Long userId) {
        return new ScreenshotSummary(
                screenshotRepository.countByUserId(userId),
                screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.ORGANIZED),
                screenshotRepository.countByUserIdAndStatusNotAndLaterFalse(userId, ScreenshotStatus.ORGANIZED),
                screenshotRepository.countByUserIdAndLaterTrue(userId));
    }

    /** 홈에 보여줄 최근 폴더. 최신순은 폴더 안에서 가장 최근에 올린 사진으로 정한다. */
    public HomeFolders recentFolders(Long userId) {
        List<FolderActivity> folders = screenshotRepository.findFolderActivities(userId);
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        List<HomeFolder> cards = folders.stream()
                .limit(HOME_FOLDER_COUNT)
                .map(folder -> new HomeFolder(folder.categoryId(), folder.name(), folder.count(),
                        daysAgo(folder.lastUploadedAt(), today), coverId(userId, folder.categoryId())))
                .toList();
        return new HomeFolders(cards);
    }

    private Long coverId(Long userId, Long categoryId) {
        return screenshotRepository.findFirstByUserIdAndCategoryIdOrderByUploadedAtDescIdDesc(userId, categoryId)
                .map(Screenshot::getId)
                .orElse(null);
    }

    private static String daysAgo(Instant uploadedAt, LocalDate today) {
        long days = ChronoUnit.DAYS.between(LocalDate.ofInstant(uploadedAt, Screenshot.ZONE), today);
        if (days <= 0) {
            return "오늘";
        }
        return days == 1 ? "어제" : days + "일 전";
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
