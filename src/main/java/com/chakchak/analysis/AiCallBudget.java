package com.chakchak.analysis;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 하루 AI 호출 한도. 무료 등급을 넘지 않도록 보낼 때마다 센다.
 * 실패한 호출과 내부 재호출도 모두 센다. (실패·재호출이 한도에 들어가는지 문서에 없으므로 보수적으로 센다.)
 * 날짜는 Google의 일일 한도가 초기화되는 태평양 시간 자정을 기준으로 바꾼다.
 * 서버 메모리에만 두므로 재시작하면 0으로 돌아간다. 단일 서버에서만 맞다.
 */
@Component
public class AiCallBudget {

    private final int dailyLimit;
    private final ZoneId zone;
    private final Clock clock;
    private LocalDate day;
    private int used;

    @Autowired
    public AiCallBudget(@Value("${app.ai.daily-call-limit}") int dailyLimit,
                        @Value("${app.ai.quota-zone:America/Los_Angeles}") String zone) {
        this(dailyLimit, ZoneId.of(zone), Clock.systemUTC());
    }

    public AiCallBudget(int dailyLimit, ZoneId zone, Clock clock) {
        if (dailyLimit < 0) {
            throw new IllegalArgumentException("하루 호출 한도는 0 이상이어야 합니다.");
        }
        this.dailyLimit = dailyLimit;
        this.zone = zone;
        this.clock = clock;
    }

    /** 호출 한 번을 쓴다. 한도를 다 썼으면 쓰지 않고 false */
    public synchronized boolean tryAcquire() {
        rollOver();
        if (used >= dailyLimit) {
            return false;
        }
        used++;
        return true;
    }

    public synchronized int remaining() {
        rollOver();
        return dailyLimit - used;
    }

    public synchronized int used() {
        rollOver();
        return used;
    }

    private void rollOver() {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
    }
}
