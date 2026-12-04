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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 만료 알림 발송. 보내기 전에 발송 기록을 먼저 커밋해 같은 만료일을 두 번 보내지 않고,
 * 전송은 느릴 수 있어 트랜잭션 밖에서 한다. 등록 직후의 발송만 실패한 기기에 같은 처리 안에서 다시 보낸다.
 * 09:00 발송과, 처리가 끝난 뒤의 재시도는 없다.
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

    /** 등록 직후 발송의 재시도 전에 기다리는 시간. 개수가 재시도 횟수다. */
    @Value("${app.notification.retry-delays:2s,5s}")
    private List<Duration> retryDelays;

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

    private record Delivery(Long logId, Long screenshotId, Long userId, List<PushDevice> devices, String payload) {
    }

    /** 한 항목의 오류가 다른 항목의 발송을 막지 않는다. */
    private void send(Long screenshotId, boolean immediate, Instant now) {
        if (!pushSender.isConfigured()) {
            return;
        }
        try {
            Delivery delivery = transactionTemplate.execute(status -> claim(screenshotId, immediate, now));
            if (delivery != null) {
                deliver(delivery, immediate ? retryDelays : List.of(), now);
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
        return new Delivery(record.getId(), screenshotId, user.getId(), devices, payload(screenshot, today));
    }

    /**
     * 다시 보내기 직전에 확인한다. 그사이 삭제·사용 완료·알림 끄기·폴더 이동·만료일 변경이 있었거나
     * 실패한 기기의 구독이 없어졌으면(로그아웃, 다른 계정으로 이동) null. 보낼 것이 있으면 같은 기록의 시도 횟수를 올린다.
     */
    private Delivery reclaim(Delivery delivery, List<PushDevice> failed, Instant now) {
        Screenshot screenshot = screenshotRepository.findByIdForUpdate(delivery.screenshotId()).orElse(null);
        if (screenshot == null) {
            return null;
        }
        NotificationLog record = notificationLogRepository.findById(delivery.logId()).orElse(null);
        LocalDate today = today(now);
        if (record == null || !screenshot.isAlertTarget(today)
                || !screenshot.getExpiryDate().equals(record.getTargetExpiryDate())) {
            return null;
        }
        Set<String> endpoints = failed.stream().map(PushDevice::endpoint).collect(Collectors.toSet());
        List<PushDevice> devices = subscriptionRepository.findByUserIdOrderById(delivery.userId()).stream()
                .map(PushSubscription::device)
                .filter(device -> endpoints.contains(device.endpoint()))
                .toList();
        if (devices.isEmpty()) {
            return null;
        }
        record.retry(Instant.now());
        return new Delivery(record.getId(), delivery.screenshotId(), delivery.userId(), devices,
                payload(screenshot, today));
    }

    /** 성공한 기기와 구독이 만료된 기기는 다시 보내지 않고, 실패한 기기에만 delays의 수만큼 다시 보낸다. */
    private void deliver(Delivery delivery, List<Duration> delays, Instant now) {
        int sent = 0;
        int expired = 0;
        Delivery attempt = delivery;
        for (int retries = 0; attempt != null; retries++) {
            List<PushDevice> failed = new ArrayList<>();
            for (PushDevice device : attempt.devices()) {
                PushOutcome outcome = pushSender.send(device, attempt.payload());
                if (outcome == PushOutcome.SENT) {
                    sent++;
                } else if (outcome == PushOutcome.EXPIRED) {
                    pushService.removeDevice(delivery.userId(), device.endpoint());
                    expired++;
                } else {
                    failed.add(device);
                }
            }
            attempt = failed.isEmpty() || retries >= delays.size() || !pause(delays.get(retries)) ? null
                    : transactionTemplate.execute(status -> reclaim(delivery, failed, now));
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

    /** @return 끝까지 기다렸으면 true. 중단 요청을 받으면 다시 보내지 않는다. */
    private static boolean pause(Duration delay) {
        try {
            Thread.sleep(delay);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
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
