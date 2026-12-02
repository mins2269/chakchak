package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.analysis.AiBudgetExceededException;
import com.chakchak.analysis.AiCallBudget;
import com.chakchak.analysis.AiClassifier;
import com.chakchak.analysis.AiException;
import com.chakchak.analysis.AiGateway;
import com.chakchak.analysis.AiRateLimiter;
import com.chakchak.analysis.AiRequest;
import com.chakchak.analysis.AiTransientException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 분당 호출 한도와 20장 순차 분석의 호출 간격. 가상 시간을 써서 기다리지 않고 시험한다. */
class AiRateLimiterTests {

    private static final Instant START = Instant.parse("2026-12-03T00:00:00Z");
    private static final AiRequest REQUEST = new AiRequest("글자", List.of("쿠폰"), LocalDate.of(2026, 12, 3));

    /** 기다리면 시각이 그만큼 흐르는 가상 시간 */
    static class VirtualTime extends Clock implements AiRateLimiter.Sleeper {
        Instant now = START;

        @Override
        public void sleep(Duration duration) {
            now = now.plus(duration);
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        long seconds() {
            return Duration.between(START, now).toMillis() / 1000;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void 분당_한도까지는_바로_호출하고_다음은_자리가_날_때까지_기다린다() {
        VirtualTime time = new VirtualTime();
        AiRateLimiter limiter = new AiRateLimiter(10, time, time);

        for (int i = 0; i < 10; i++) {
            limiter.acquire();
        }
        assertThat(time.seconds()).isZero();

        limiter.acquire();

        // 첫 호출이 60초 구간에서 빠져야 열 한 번째를 호출한다.
        assertThat(time.seconds()).isEqualTo(60);
    }

    @Test
    void 구간이_지나면_다시_바로_호출한다() {
        VirtualTime time = new VirtualTime();
        AiRateLimiter limiter = new AiRateLimiter(2, time, time);
        limiter.acquire();
        limiter.acquire();

        time.advance(Duration.ofSeconds(61));
        limiter.acquire();
        limiter.acquire();

        assertThat(time.seconds()).isEqualTo(61);
    }

    @Test
    void 한도는_1_이상이어야_하고_기다리다_중단되면_오류다() {
        assertThatThrownBy(() -> new AiRateLimiter(0, Clock.systemUTC(), d -> { }))
                .isInstanceOf(IllegalArgumentException.class);
        AiRateLimiter interrupted = new AiRateLimiter(1, Clock.systemUTC(), d -> {
            throw new InterruptedException();
        });
        interrupted.acquire();

        assertThatThrownBy(interrupted::acquire).isInstanceOf(AiException.class);
        assertThat(Thread.interrupted()).isTrue();
    }

    @Test
    void 이십_장을_순서대로_분석해도_어느_60초_구간에서도_분당_10회를_넘지_않는다() {
        VirtualTime time = new VirtualTime();
        List<Instant> calls = new ArrayList<>();
        AiGateway gateway = gateway(time, 10, 300, calls, Integer.MAX_VALUE);

        for (int item = 1; item <= 20; item++) {
            time.advance(Duration.ofSeconds(3)); // 글자를 읽는 시간
            gateway.call(REQUEST);
        }

        assertThat(calls).hasSize(20);
        assertNoWindowExceeds(calls, 10);
        // 앞의 10장은 바로 호출하고, 열한 번째부터는 처음 호출이 구간을 벗어난 뒤에 호출한다.
        assertThat(secondsOf(calls, 0)).isEqualTo(3);
        assertThat(secondsOf(calls, 9)).isEqualTo(30);
        assertThat(secondsOf(calls, 10)).isEqualTo(63);
        assertThat(secondsOf(calls, 19)).isEqualTo(90);
    }

    @Test
    void 내부_재호출도_분당_한도에_포함된다() {
        VirtualTime time = new VirtualTime();
        List<Instant> calls = new ArrayList<>();
        // 다섯 장은 첫 호출이 503이라 한 번 더 호출한다. (20장, 호출 25번)
        AiGateway gateway = gateway(time, 10, 300, calls, 5);

        for (int item = 1; item <= 20; item++) {
            time.advance(Duration.ofSeconds(3));
            gateway.call(REQUEST);
        }

        assertThat(calls).hasSize(25);
        assertNoWindowExceeds(calls, 10);
    }

    @Test
    void 하루_한도를_넘기면_분당_간격과_상관없이_멈춘다() {
        VirtualTime time = new VirtualTime();
        List<Instant> calls = new ArrayList<>();
        AiGateway gateway = gateway(time, 10, 12, calls, Integer.MAX_VALUE);

        for (int item = 1; item <= 12; item++) {
            gateway.call(REQUEST);
        }

        assertThatThrownBy(() -> gateway.call(REQUEST)).isInstanceOf(AiBudgetExceededException.class);
        assertThat(calls).hasSize(12);
        assertNoWindowExceeds(calls, 10);
    }

    /**
     * @param transientFirst 앞의 몇 장은 첫 호출이 일시 오류인지. 장마다 한 번만 실패한다.
     */
    private AiGateway gateway(VirtualTime time, int perMinute, int daily, List<Instant> calls, int transientFirst) {
        int[] itemsSeen = {0};
        boolean[] failedOnce = {false};
        AiClassifier classifier = request -> {
            calls.add(time.instant());
            return "{}";
        };
        AiClassifier flaky = request -> {
            calls.add(time.instant());
            if (itemsSeen[0] < transientFirst && !failedOnce[0]) {
                failedOnce[0] = true;
                throw new AiTransientException("503");
            }
            failedOnce[0] = false;
            itemsSeen[0]++;
            return "{}";
        };
        return new AiGateway(transientFirst == Integer.MAX_VALUE ? classifier : flaky,
                new AiCallBudget(daily, ZoneId.of("America/Los_Angeles"), time),
                new AiRateLimiter(perMinute, time, time), 3, Duration.ZERO);
    }

    private static long secondsOf(List<Instant> calls, int index) {
        return Duration.between(START, calls.get(index)).toSeconds();
    }

    /** 모든 호출 시각에서 그 시각 직전 60초 안의 호출이 한도를 넘지 않는다. */
    private static void assertNoWindowExceeds(List<Instant> calls, int limit) {
        for (Instant end : calls) {
            long inWindow = calls.stream()
                    .filter(call -> !call.isAfter(end) && call.isAfter(end.minusSeconds(60)))
                    .count();
            assertThat(inWindow).as("%s까지 60초 동안의 호출 수", end).isLessThanOrEqualTo(limit);
        }
    }
}
