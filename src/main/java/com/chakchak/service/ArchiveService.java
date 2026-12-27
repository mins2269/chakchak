package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.TagNames;
import com.chakchak.dto.Archive;
import com.chakchak.dto.ExpiryField;
import com.chakchak.dto.Folder;
import com.chakchak.dto.FolderContents;
import com.chakchak.dto.ScreenshotDetail;
import com.chakchak.dto.ScreenshotItem;
import com.chakchak.dto.ScreenshotName;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 보관함 조회 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ArchiveService {

    private final ScreenshotRepository screenshotRepository;
    private final CategoryService categoryService;
    private final ExpirySuggestions expirySuggestions;
    private final UserRepository userRepository;

    public Archive folders(Long userId) {
        List<Folder> folders = categoryService.findMine(userId).stream()
                .map(category -> new Folder(category.id(), category.name(),
                        screenshotRepository.countByUserIdAndCategoryId(userId, category.id()),
                        category.alertEnabled(), category.icon()))
                .toList();
        return new Archive(folders, screenshotRepository.countByUserIdAndLaterTrue(userId));
    }

    public FolderContents category(Long userId, Long categoryId) {
        Category category = categoryService.getOwned(userId, categoryId);
        return new FolderContents(category.getName(), toItems(
                screenshotRepository.findAllByUserIdAndCategoryIdOrderByTakenOnDescUploadedAtDescIdDesc(userId, categoryId)));
    }

    public FolderContents later(Long userId) {
        return new FolderContents("나중에", toItems(
                screenshotRepository.findAllByUserIdAndLaterTrueOrderByTakenOnDescUploadedAtDescIdDesc(userId)));
    }

    public ScreenshotDetail detail(Long userId, Long screenshotId) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        Category category = screenshot.getCategory();
        ExpiryField expiry = null;
        if (screenshot.isAlertListed()) {
            AnalysisResult suggestion = expirySuggestions.find(userId, List.of(screenshotId)).get(screenshotId);
            expiry = ExpiryField.of(screenshot, suggestion, null, null);
        }
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        Long dday = screenshot.isAlertTarget(today)
                ? ChronoUnit.DAYS.between(today, screenshot.getExpiryDate()) : null;
        boolean urgent = dday != null && dday <= userRepository.findById(userId).orElseThrow().getNotifyDays();
        return new ScreenshotDetail(screenshot.getId(), screenshot.getTakenOn(),
                category == null ? null : category.getId(),
                category == null ? null : category.getName(),
                screenshot.isLater(),
                screenshot.getTags().stream().flatMap(tag -> TagNames.split(tag.getName()).stream()).toList(),
                screenshot.getMemo(), ScreenshotName.of(screenshot), expiry,
                screenshot.getUsedAt() != null,
                screenshot.isAlertTarget(today) ? ExpiryWarning.removing(1) : null,
                screenshot.hasPendingExpiry(today) ? ExpiryWarning.deleting(1) : null,
                screenshot.getTitle(), dday, urgent,
                screenshot.getExpiryStatus() == ExpiryStatus.CONFIRMED ? screenshot.getExpiryDate() : null);
    }

    private List<ScreenshotItem> toItems(List<Screenshot> screenshots) {
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        return screenshots.stream()
                .map(screenshot -> new ScreenshotItem(screenshot.getId(), screenshot.getTakenOn(),
                        screenshot.isAlertTarget(today), screenshot.hasPendingExpiry(today)))
                .toList();
    }
}
