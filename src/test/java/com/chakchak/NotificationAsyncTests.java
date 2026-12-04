package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.NotificationStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.push.PushOutcome;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.NotificationLogRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AccountDeletionService;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.PushService;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 실제로 커밋해 확인한다: 만료일 저장은 발송과 재시도를 기다리지 않는다. 만든 계정은 끝에 지운다. */
class NotificationAsyncTests extends IntegrationTest {

    private static final String EMAIL = "async@example.com";

    @Autowired UserService userService;
    @Autowired ExpiryService expiryService;
    @Autowired PushService pushService;
    @Autowired AccountDeletionService accountDeletionService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired NotificationLogRepository logRepository;
    @Autowired TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 만료일_저장은_알림_전용_스레드의_발송과_재시도를_기다리지_않는다() throws Exception {
        userService.signUp(EMAIL, "password1");
        LoginUser me = (LoginUser) userDetailsService.loadUserByUsername(EMAIL);
        try {
            pushService.subscribe(me.getId(), "https://web.push.apple.com/async-token",
                    Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]),
                    Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]));
            Long screenshotId = transactionTemplate.execute(status -> {
                Screenshot screenshot = screenshotRepository.save(Screenshot.upload(
                        userRepository.findById(me.getId()).orElseThrow(), "async.png", "image/png", "async", null,
                        Instant.now()));
                screenshot.organize(categoryRepository.findAllByUserIdOrderById(me.getId()).stream()
                        .filter(category -> category.getName().equals("쿠폰")).findFirst().orElseThrow());
                return screenshot.getId();
            });
            var release = new CountDownLatch(1);
            var attempts = new CountDownLatch(3);
            List<String> threads = new CopyOnWriteArrayList<>();
            when(pushSender.isConfigured()).thenReturn(true);
            when(pushSender.send(any(), anyString())).thenAnswer(call -> {
                threads.add(Thread.currentThread().getName());
                release.await(10, TimeUnit.SECONDS);
                attempts.countDown();
                return PushOutcome.FAILED;
            });

            expiryService.choose(me.getId(), screenshotId,
                    new ExpirySelection(ExpiryChoice.REGISTER, LocalDate.now(Screenshot.ZONE).plusDays(1)));

            // 전송이 막혀 있어도 저장은 끝났다.
            assertThat(attempts.getCount()).isEqualTo(3);
            release.countDown();
            assertThat(attempts.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(threads).hasSize(3).allMatch(name -> name.startsWith("notification-"));
            var status = NotificationStatus.PENDING;
            for (int i = 0; i < 100 && status == NotificationStatus.PENDING; i++) {
                Thread.sleep(50);
                status = logRepository.findAllByScreenshotId(screenshotId).getFirst().getStatus();
            }
            assertThat(status).isEqualTo(NotificationStatus.FAILED);
        } finally {
            accountDeletionService.delete(me.getId(), "password1");
        }
    }
}
