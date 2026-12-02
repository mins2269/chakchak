package com.chakchak.analysis;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 분당 호출 한도. 어느 60초 구간을 잡아도 호출이 perMinute번을 넘지 않게, 자리가 날 때까지 기다린다.
 * 내부 재호출도 같은 관문을 지나므로 모두 센다. 서버 메모리에서만 세므로 단일 서버에서만 맞다.
 */
@Component
public class AiRateLimiter {

    private static final Duration WINDOW = Duration.ofSeconds(60);

    /** 기다리는 방법. 시험에서는 가상 시간으로 바꾼다. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final int perMinute;
    private final Clock clock;
    private final Sleeper sleeper;
    private final Deque<Instant> recent = new ArrayDeque<>();

    @Autowired
    public AiRateLimiter(@Value("${app.ai.per-minute-limit}") int perMinute) {
        this(perMinute, Clock.systemUTC(), duration -> Thread.sleep(duration.toMillis()));
    }

    public AiRateLimiter(int perMinute, Clock clock, Sleeper sleeper) {
        if (perMinute < 1) {
            throw new IllegalArgumentException("분당 호출 한도는 1 이상이어야 합니다.");
        }
        this.perMinute = perMinute;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    public int perMinute() {
        return perMinute;
    }

    /** 호출 한 번의 자리를 얻을 때까지 기다린다. */
    public void acquire() {
        while (true) {
            Duration wait;
            synchronized (this) {
                Instant now = clock.instant();
                while (!recent.isEmpty() && !recent.peekFirst().plus(WINDOW).isAfter(now)) {
                    recent.pollFirst();
                }
                if (recent.size() < perMinute) {
                    recent.addLast(now);
                    return;
                }
                wait = Duration.between(now, recent.peekFirst().plus(WINDOW));
            }
            try {
                sleeper.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiException("AI 호출을 기다리다 중단되었습니다.");
            }
        }
    }
}
