package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.security.LoginAttemptLimiter;
import com.chakchak.security.SignupLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AttemptLimiterTests {

    private static final String EMAIL = "tester@example.com";
    private static final String IP = "203.0.113.1";

    private final MutableClock clock = new MutableClock();
    private final LoginAttemptLimiter login = new LoginAttemptLimiter(clock);
    private final SignupLimiter signup = new SignupLimiter(clock);

    @Test
    void 다섯_번_실패하면_5분_동안_막고_그_뒤에는_풀린다() {
        fail(4);
        assertThat(login.tryStart(EMAIL, IP)).isTrue();
        assertThat(login.failed(EMAIL, IP)).isTrue();

        assertThat(login.tryStart(EMAIL, IP)).isFalse();
        clock.advance(Duration.ofMinutes(5).minusSeconds(1));
        // 막힌 동안의 시도는 차단 시간을 늘리지 않는다.
        assertThat(login.tryStart(EMAIL, IP)).isFalse();
        clock.advance(Duration.ofSeconds(1));
        assertThat(login.tryStart(EMAIL, IP)).isTrue();
    }

    @Test
    void 다른_이메일이나_다른_IP는_따로_센다() {
        fail(5);

        assertThat(login.tryStart("other@example.com", IP)).isTrue();
        assertThat(login.tryStart(EMAIL, "203.0.113.2")).isTrue();
    }

    @Test
    void 성공하면_실패_횟수를_지운다() {
        fail(4);
        assertThat(login.tryStart(EMAIL, IP)).isTrue();
        login.succeeded(EMAIL, IP);

        fail(4);
        assertThat(login.tryStart(EMAIL, IP)).isTrue();
    }

    @Test
    void 확인_중인_시도도_세어_동시에_보내도_다섯_번까지만_받는다() {
        for (int i = 0; i < 5; i++) {
            assertThat(login.tryStart(EMAIL, IP)).isTrue();
        }
        assertThat(login.tryStart(EMAIL, IP)).isFalse();

        login.cancelled(EMAIL, IP);
        assertThat(login.tryStart(EMAIL, IP)).isTrue();
    }

    @Test
    void 가입은_IP마다_1시간에_10번까지_받는다() {
        assertThat(signup.tryAcquire(IP)).isTrue();
        clock.advance(Duration.ofMinutes(30));
        for (int i = 0; i < 9; i++) {
            assertThat(signup.tryAcquire(IP)).isTrue();
        }
        assertThat(signup.tryAcquire(IP)).isFalse();
        assertThat(signup.tryAcquire("203.0.113.2")).isTrue();

        // 처음 요청만 1시간이 지났으므로 하나만 더 받는다.
        clock.advance(Duration.ofMinutes(30));
        assertThat(signup.tryAcquire(IP)).isTrue();
        assertThat(signup.tryAcquire(IP)).isFalse();
    }

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            assertThat(login.tryStart(EMAIL, IP)).isTrue();
            login.failed(EMAIL, IP);
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-12-03T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
