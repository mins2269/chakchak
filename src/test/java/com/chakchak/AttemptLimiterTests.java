package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.security.SignupLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AttemptLimiterTests {

    private static final String IP = "203.0.113.1";

    private final MutableClock clock = new MutableClock();
    private final SignupLimiter signup = new SignupLimiter(clock);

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
