package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.dto.AlertItem;
import com.chakchak.dto.ConfirmItem;
import com.chakchak.dto.Inbox;
import com.chakchak.dto.InboxSection;
import com.chakchak.dto.ScreenshotName;
import com.chakchak.repository.ScreenshotRepository;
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
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MM.dd");

    private final ScreenshotRepository screenshotRepository;
    private final ExpirySuggestions expirySuggestions;

    /** @param expanded 전체를 보여줄 구역: {@value #CONFIRM}, {@value #UPCOMING}, {@value #EXPIRED} */
    public Inbox open(Long userId, Set<String> expanded, LocalDate today) {
        List<Screenshot> listed = screenshotRepository.findAlertListed(userId);
        List<Screenshot> unconfirmed = listed.stream().filter(Screenshot::needsExpiryCheck).toList();
        Map<Long, AnalysisResult> suggestions =
                expirySuggestions.find(userId, unconfirmed.stream().map(Screenshot::getId).toList());
        // AI가 읽은 만료일이 이른 것부터, 날짜가 없으면 뒤에 둔다. 같으면 최근에 올린 순서를 유지한다.
        List<ConfirmItem> toConfirm = unconfirmed.stream()
                .sorted(Comparator.comparing((Screenshot screenshot) -> aiDate(suggestions.get(screenshot.getId())),
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(screenshot -> {
                    LocalDate date = aiDate(suggestions.get(screenshot.getId()));
                    return new ConfirmItem(screenshot.getId(), ScreenshotName.of(screenshot),
                            date == null ? null : shortDate(date, today));
                })
                .toList();

        Comparator<Screenshot> byExpiry = Comparator.comparing(Screenshot::getExpiryDate);
        List<AlertItem> upcoming = listed.stream()
                .filter(screenshot -> screenshot.isAlertTarget(today))
                .sorted(byExpiry)
                .map(screenshot -> new AlertItem(screenshot.getId(), folderName(screenshot),
                        dday(screenshot.getExpiryDate(), today), screenshot.getExpiryDate().format(FULL)))
                .toList();
        // 최근에 만료된 것부터
        List<AlertItem> expired = listed.stream()
                .filter(screenshot -> screenshot.isExpired(today))
                .sorted(byExpiry.reversed())
                .map(screenshot -> new AlertItem(screenshot.getId(), folderName(screenshot), null,
                        shortDate(screenshot.getExpiryDate(), today)))
                .toList();
        return new Inbox(InboxSection.of(CONFIRM, toConfirm, expanded),
                InboxSection.of(UPCOMING, upcoming, expanded),
                InboxSection.of(EXPIRED, expired, expanded));
    }

    /** 알림 탭의 항목은 모두 알림이 켜진 폴더에 있다. */
    private static String folderName(Screenshot screenshot) {
        return screenshot.getCategory().getName();
    }

    private static LocalDate aiDate(AnalysisResult result) {
        return result == null || result.isFailure() ? null : result.getExpiryDate();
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

    private static String dday(LocalDate expiry, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, expiry);
        return days == 0 ? "D-day" : "D-" + days;
    }

    /** 올해의 날짜는 연도를 뺀다. */
    private static String shortDate(LocalDate date, LocalDate today) {
        return date.format(date.getYear() == today.getYear() ? SHORT : FULL);
    }
}
