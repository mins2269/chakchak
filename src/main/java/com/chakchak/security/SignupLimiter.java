package com.chakchak.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * 가입 요청은 IP마다 {@link #WINDOW} 동안 {@link #MAX_REQUESTS}번까지 받는다. 실패한 가입도 센다.
 * 막힌 요청은 세지 않는다. 기록은 메모리에 두므로 서버가 한 대일 때만 맞고, 재시작하면 사라진다.
 */
public class SignupLimiter {

    public static final int MAX_REQUESTS = 10;
    public static final Duration WINDOW = Duration.ofHours(1);
    private static final Duration PURGE_INTERVAL = Duration.ofMinutes(10);

    private final Clock clock;
    private final Map<String, Deque<Instant>> requests = new HashMap<>();
    private Instant nextPurge = Instant.MIN;

    public SignupLimiter(Clock clock) {
        this.clock = clock;
    }

    /** @return 받아도 되면 true이고 이번 요청을 센다. */
    public synchronized boolean tryAcquire(String ip) {
        Instant now = clock.instant();
        purge(now);
        Deque<Instant> times = requests.computeIfAbsent(ip, key -> new ArrayDeque<>());
        dropOld(times, now);
        if (times.size() >= MAX_REQUESTS) {
            return false;
        }
        times.addLast(now);
        return true;
    }

    public synchronized void clear() {
        requests.clear();
    }

    private void dropOld(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !now.isBefore(times.peekFirst().plus(WINDOW))) {
            times.removeFirst();
        }
    }

    private void purge(Instant now) {
        if (now.isBefore(nextPurge)) {
            return;
        }
        requests.values().removeIf(times -> {
            dropOld(times, now);
            return times.isEmpty();
        });
        nextPurge = now.plus(PURGE_INTERVAL);
    }
}
