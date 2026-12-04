package com.chakchak.service;

import com.chakchak.domain.NotificationLog;
import com.chakchak.domain.PushDevice;
import com.chakchak.domain.PushSubscription;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.push.PushOutcome;
import com.chakchak.push.PushSender;
import com.chakchak.repository.NotificationLogRepository;
import com.chakchak.repository.PushSubscriptionRepository;
import com.chakchak.repository.ScreenshotRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 만료 알림 발송. 보내기 전에 발송 기록을 먼저 커밋해 같은 만료일을 두 번 보내지 않고,
 * 전송은 느릴 수 있어 트랜잭션 밖에서 한다. 실패한 발송의 재시도는 아직 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExpiryNotificationService {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM/dd");

    private final ScreenshotRepository screenshotRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final PushSubscriptionRepository subscriptionRepository;
    private final PushService pushService;
    private final PushSender pushSender;
    private final TransactionTemplate transactionTemplate;

    /** 등록 직후: 남은 날이 알림 일수보다 짧은 항목만 보낸다. */
    public void sendImmediately(List<Long> screenshotIds, Instant now) {
        screenshotIds.forEach(id -> send(id, true, now));
    }

    /** 매일 09:00: 남은 날이 알림 일수 이하이고 아직 보내지 않은 항목을 보낸다. */
    public void sendDue(Instant now) {
        LocalDate today = today(now);
        screenshotRepository.findAlertCandidateIds(today, today.plusDays(User.MAX_NOTIFY_DAYS))
                .forEach(id -> send(id, false, now));
    }

    private record Delivery(Long logId, Long userId, List<PushDevice> devices, String payload) {
    }

    /** 한 항목의 오류가 다른 항목의 발송을 막지 않는다. */
    private void send(Long screenshotId, boolean immediate, Instant now) {
        if (!pushSender.isConfigured()) {
            return;
        }
        try {
            Delivery delivery = transactionTemplate.execute(status -> claim(screenshotId, immediate, now));
            if (delivery != null) {
                deliver(delivery, now);
            }
        } catch (RuntimeException e) {
            // 예외 메시지에는 구독 주소나 폴더 이름이 담길 수 있어 종류만 남긴다.
            log.error("만료 알림을 처리하지 못했습니다. screenshot={} error={}", screenshotId, e.getClass().getSimpleName());
        }
    }

    /** 보낼 항목이면 발송 기록을 만든다. 보낼 것이 없거나 구독한 기기가 없으면 null (기록도 만들지 않는다). */
    private Delivery claim(Long screenshotId, boolean immediate, Instant now) {
        // 트랜잭션의 첫 조회로 잠가, 같은 항목의 발송·수정·삭제와 겹치지 않게 한다.
        Screenshot screenshot = screenshotRepository.findByIdForUpdate(screenshotId).orElse(null);
        if (screenshot == null) {
            return null;
        }
        User user = screenshot.getUser();
        LocalDate today = today(now);
        boolean due = immediate ? screenshot.isAlertImmediate(today, user.getNotifyDays())
                : screenshot.isAlertDue(today, user.getNotifyDays());
        if (!due || notificationLogRepository
                .existsByScreenshotIdAndTargetExpiryDate(screenshotId, screenshot.getExpiryDate())) {
            return null;
        }
        List<PushDevice> devices = subscriptionRepository.findByUserIdOrderById(user.getId()).stream()
                .map(PushSubscription::device).toList();
        if (devices.isEmpty()) {
            return null;
        }
        NotificationLog record = notificationLogRepository.save(NotificationLog.start(screenshot, now));
        return new Delivery(record.getId(), user.getId(), devices, payload(screenshot, today));
    }

    private void deliver(Delivery delivery, Instant now) {
        int sent = 0;
        int expired = 0;
        for (PushDevice device : delivery.devices()) {
            PushOutcome outcome = pushSender.send(device, delivery.payload());
            if (outcome == PushOutcome.SENT) {
                sent++;
            } else if (outcome == PushOutcome.EXPIRED) {
                pushService.removeDevice(delivery.userId(), device.endpoint());
                expired++;
            }
        }
        boolean delivered = sent > 0;
        boolean noDeviceLeft = expired == delivery.devices().size();
        // 보내는 동안 스크린샷을 지웠으면 기록도 없다.
        transactionTemplate.executeWithoutResult(status -> notificationLogRepository.findById(delivery.logId())
                .ifPresent(record -> {
                    if (delivered) {
                        record.markSent(now);
                    } else if (noDeviceLeft) {
                        // 구독이 없는 것과 같다. 다시 구독하면 보낼 수 있게 기록을 지운다.
                        notificationLogRepository.delete(record);
                    } else {
                        record.markFailed();
                    }
                }));
    }

    private static String payload(Screenshot screenshot, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, screenshot.getExpiryDate());
        String when = days == 0 ? " 오늘 만료돼요" : " 만료 " + days + "일 전이에요";
        return MAPPER.writeValueAsString(Map.of(
                "title", "착착",
                "body", screenshot.getCategory().getName() + when
                        + " (" + screenshot.getExpiryDate().format(MONTH_DAY) + ")",
                "url", "/archive/screenshots/" + screenshot.getId()));
    }

    private static LocalDate today(Instant now) {
        return LocalDate.ofInstant(now, Screenshot.ZONE);
    }
}
