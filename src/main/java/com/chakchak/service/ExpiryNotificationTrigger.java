package com.chakchak.service;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** 만료 알림을 보내는 두 시점: 등록을 커밋한 직후, 매일 09:00(한국 시간). */
@Component
@RequiredArgsConstructor
public class ExpiryNotificationTrigger {

    private final ExpiryNotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener
    public void onRegistered(AlertRegisteredEvent event) {
        notificationService.sendImmediately(event.screenshotIds(), Instant.now());
    }

    @Scheduled(cron = "${app.notification.daily-cron:0 0 9 * * *}", zone = "Asia/Seoul")
    public void daily() {
        notificationService.sendDue(Instant.now());
    }
}
