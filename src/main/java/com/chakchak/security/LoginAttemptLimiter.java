package com.chakchak.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * 같은 이메일+IP에서 {@link #MAX_FAILURES}회 실패하면 {@link #BLOCK_TIME} 동안 로그인을 막는다.
 * 마지막 실패 뒤로 같은 시간이 지나면 실패 횟수를 잊고, 성공하면 바로 지운다.
 * 기록은 메모리에 두므로 서버가 한 대일 때만 맞고, 재시작하면 사라진다.
 */
public class LoginAttemptLimiter {

    public static final int MAX_FAILURES = 5;
    public static final Duration BLOCK_TIME = Duration.ofMinutes(5);
    private static final Duration PURGE_INTERVAL = Duration.ofMinutes(1);

    private final Clock clock;
    private final Map<Key, Attempts> attempts = new HashMap<>();
    private Instant nextPurge = Instant.MIN;

    public LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * 비밀번호를 확인하기 전에 부른다. 확인 중인 시도도 세므로 동시에 보내도 한도를 넘지 못한다.
     * true를 받으면 {@link #succeeded}, {@link #failed}, {@link #cancelled} 중 하나를 꼭 부른다.
     */
    public synchronized boolean tryStart(String email, String ip) {
        Instant now = clock.instant();
        purge(now);
        Attempts record = attempts.computeIfAbsent(new Key(email, ip), key -> new Attempts());
        record.forgetOldFailures(now);
        if (record.failures + record.pending >= MAX_FAILURES) {
            return false;
        }
        record.pending++;
        return true;
    }

    public synchronized void succeeded(String email, String ip) {
        finish(email, ip, record -> record.failures = 0);
    }

    /** @return 이번 실패로 막기 시작했으면 true */
    public synchronized boolean failed(String email, String ip) {
        Instant now = clock.instant();
        Attempts record = attempts.computeIfAbsent(new Key(email, ip), key -> new Attempts());
        record.forgetOldFailures(now);
        record.pending = Math.max(0, record.pending - 1);
        record.failures++;
        record.lastFailureAt = now;
        return record.failures == MAX_FAILURES;
    }

    /** 비밀번호가 맞는지 판단하지 못한 시도(서버 오류 등)는 세지 않는다. */
    public synchronized void cancelled(String email, String ip) {
        finish(email, ip, record -> { });
    }

    public synchronized void clear() {
        attempts.clear();
    }

    private void finish(String email, String ip, java.util.function.Consumer<Attempts> change) {
        Key key = new Key(email, ip);
        Attempts record = attempts.get(key);
        if (record == null) {
            return;
        }
        record.pending = Math.max(0, record.pending - 1);
        change.accept(record);
        if (record.isEmpty()) {
            attempts.remove(key);
        }
    }

    /** 다시 오지 않는 이메일의 기록이 쌓이지 않게 가끔 지운다. */
    private void purge(Instant now) {
        if (now.isBefore(nextPurge)) {
            return;
        }
        attempts.values().removeIf(record -> {
            record.forgetOldFailures(now);
            return record.isEmpty();
        });
        nextPurge = now.plus(PURGE_INTERVAL);
    }

    private record Key(String email, String ip) {
    }

    private static final class Attempts {

        private int failures;
        private int pending;
        private Instant lastFailureAt;

        private void forgetOldFailures(Instant now) {
            if (failures > 0 && !now.isBefore(lastFailureAt.plus(BLOCK_TIME))) {
                failures = 0;
            }
        }

        private boolean isEmpty() {
            return failures == 0 && pending == 0;
        }
    }
}
