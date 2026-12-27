package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.push.PushOutcome;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.PushService;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 실제로 커밋해 등록 직후의 발송까지 확인한다. 'send-'로 시작하는 사용자의 데이터는 끝나면 지운다. */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ExpiryNotificationCommitTests extends IntegrationTest {

    private static final String OWNED = "(select id from users where email like 'send-%')";
    private static final String SHOTS = "(select id from screenshot where user_id in " + OWNED + ")";

    @Autowired UserService userService;
    @Autowired ExpiryService expiryService;
    @Autowired PushService pushService;
    @Autowired UserRepository userRepository;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired CategoryRepository categoryRepository;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from notification_log where screenshot_id in " + SHOTS);
        jdbcTemplate.update("delete from screenshot where user_id in " + OWNED);
        jdbcTemplate.update("delete from push_subscription where user_id in " + OWNED);
        jdbcTemplate.update("delete from category where user_id in " + OWNED);
        jdbcTemplate.update("delete from users where email like 'send-%'");
    }

    @Test
    void 등록을_커밋하면_바로_보내고_결과를_기록한다() throws Exception {
        when(pushSender.isConfigured()).thenReturn(true);
        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.SENT);
        String email = "send-" + System.nanoTime() + "@example.com";
        userService.signUp("sub-" + email, email);
        Long userId = ((LoginUser) userDetailsService.loadUserByUsername(email)).getId();
        pushService.subscribe(userId, "https://web.push.apple.com/send-" + System.nanoTime(),
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]),
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]));
        Long id = transactionTemplate.execute(status -> {
            User owner = userRepository.findById(userId).orElseThrow();
            Screenshot screenshot = screenshotRepository.save(Screenshot.upload(owner,
                    "send-" + System.nanoTime() + ".png", "image/png", "send", null, Instant.now()));
            Long categoryId = jdbcTemplate.queryForObject(
                    "select id from category where user_id = ? and name = '쿠폰'", Long.class, userId);
            screenshot.organize(categoryRepository.findById(categoryId).orElseThrow());
            return screenshot.getId();
        });

        expiryService.choose(userId, id,
                new ExpirySelection(ExpiryChoice.REGISTER, LocalDate.now(Screenshot.ZONE)));

        verify(pushSender, timeout(5000)).send(any(), anyString());
        String status = null;
        for (int i = 0; i < 50 && !"SENT".equals(status); i++) {
            Thread.sleep(100);
            status = jdbcTemplate.queryForList("select status from notification_log where screenshot_id = ?",
                    String.class, id).stream().findFirst().orElse(null);
        }
        assertThat(status).isEqualTo("SENT");
    }
}
