package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.AlertItem;
import com.chakchak.dto.ConfirmItem;
import com.chakchak.dto.Inbox;
import com.chakchak.dto.InboxSection;
import com.chakchak.dto.ScreenshotName;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 알림 탭. 확인 필요, 다가오는 알림, 만료된 항목은 저장하지 않고 계산한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InboxService {

    public static final String CONFIRM = "confirm";
    public static final String UPCOMING = "upcoming";
    public static final String EXPIRED = "expired";
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("yyyy.MM.dd");

    private final ScreenshotRepository screenshotRepository;
    private final ExpirySuggestions expirySuggestions;
    private final UserRepository userRepository;

    /** @param expanded 전체를 보여줄 구역: {@value #CONFIRM}, {@value #UPCOMING}, {@value #EXPIRED} */
    public Inbox open(Long userId, Set<String> expanded, LocalDate today) {
        List<Screenshot> listed = screenshotRepository.findAlertListed(userId);
        int notifyDays = userRepository.findById(userId).map(User::getNotifyDays).orElse(0);
        // 확인 필요는 최근에 저장한 것부터
        List<Screenshot> unconfirmed = listed.stream().filter(Screenshot::needsExpiryCheck)
                .sorted(Comparator.comparing(InboxService::savedAt).thenComparing(Screenshot::getId).reversed())
                .toList();
        Map<Long, AnalysisResult> suggestions =
                expirySuggestions.find(userId, unconfirmed.stream().map(Screenshot::getId).toList());
        List<ConfirmItem> toConfirm = unconfirmed.stream()
                .map(screenshot -> {
                    AnalysisResult result = suggestions.get(screenshot.getId());
                    boolean suggested = result != null && !result.isFailure();
                    return new ConfirmItem(screenshot.getId(), title(screenshot), ScreenshotName.of(screenshot),
                            suggested ? result.getExpiryDate() : null, suggested ? result.getEvidence() : null);
                })
                .toList();

        Comparator<Screenshot> byExpiry = Comparator.comparing(Screenshot::getExpiryDate);
        List<AlertItem> upcoming = listed.stream()
                .filter(screenshot -> screenshot.isAlertTarget(today))
                .sorted(byExpiry)
                .map(screenshot -> {
                    long days = ChronoUnit.DAYS.between(today, screenshot.getExpiryDate());
                    return new AlertItem(screenshot.getId(), title(screenshot),
                            days == 0 ? "오늘 만료" : "D-" + days, days <= notifyDays);
                })
                .toList();
        // 최근에 만료된 것부터
        List<AlertItem> expired = listed.stream()
                .filter(screenshot -> screenshot.isExpired(today))
                .sorted(byExpiry.reversed())
                .map(screenshot -> new AlertItem(screenshot.getId(), title(screenshot), "만료됨", false))
                .toList();
        return new Inbox(InboxSection.of(CONFIRM, toConfirm, expanded),
                InboxSection.of(UPCOMING, upcoming, expanded),
                InboxSection.of(EXPIRED, expired, expanded));
    }

    /** 알림 탭의 항목은 모두 알림이 켜진 폴더에 있다. */
    private static String folderName(Screenshot screenshot) {
        return screenshot.getCategory().getName();
    }

    private static String title(Screenshot screenshot) {
        return screenshot.getTitle() != null ? screenshot.getTitle() : ScreenshotName.of(screenshot);
    }

    private static Instant savedAt(Screenshot screenshot) {
        return screenshot.getOrganizedAt() != null ? screenshot.getOrganizedAt() : screenshot.getUploadedAt();
    }

    /** 사용 완료를 확인할 항목 */
    public String usableName(Long userId, Long screenshotId, LocalDate today) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        if (!screenshot.isAlertTarget(today)) {
            throw new NotUsableException();
        }
        return folderName(screenshot) + " · " + screenshot.getExpiryDate().format(FULL) + " 만료";
    }

    @Transactional
    public void markUsed(Long userId, Long screenshotId, LocalDate today) {
        Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        if (!screenshot.isAlertTarget(today)) {
            throw new NotUsableException();
        }
        screenshot.markUsed(today, Instant.now());
    }
}
