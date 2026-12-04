package com.chakchak.analysis;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 한 사람이 하루에 AI로 보낼 수 있는 사진 수. 실제로 보낸 사진을 id로 남겨, 같은 사진은 하루에 한 번만 센다.
 * 보내기를 기다리는 사진은 '분석 중' 상태로 알 수 있으므로 여기에 두지 않는다. 날짜는 서울 자정에 바꾼다.
 * 서버 메모리에만 두므로 재시작하면 0으로 돌아간다. 단일 서버에서만 맞다.
 */
@Component
public class UserAiQuota {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final int dailyLimit;
    private final Clock clock;
    private final Map<Long, Set<Long>> sent = new HashMap<>();
    private LocalDate day;

    @Autowired
    public UserAiQuota(@Value("${app.ai.user-daily-limit}") int dailyLimit) {
        this(dailyLimit, Clock.systemUTC());
    }

    public UserAiQuota(int dailyLimit, Clock clock) {
        if (dailyLimit < 0) {
            throw new IllegalArgumentException("1인당 하루 한도는 0 이상이어야 합니다.");
        }
        this.dailyLimit = dailyLimit;
        this.clock = clock;
    }

    public int dailyLimit() {
        return dailyLimit;
    }

    /** 사진을 AI에 보냈다. 오늘 이미 센 사진이면 늘지 않는다. */
    public synchronized void recordSent(Long userId, Long screenshotId) {
        rollOver();
        sent.computeIfAbsent(userId, id -> new HashSet<>()).add(screenshotId);
    }

    /** 오늘 보낸 사진의 id */
    public synchronized Set<Long> sentToday(Long userId) {
        rollOver();
        return Set.copyOf(sent.getOrDefault(userId, Set.of()));
    }

    private void rollOver() {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        if (!today.equals(day)) {
            day = today;
            sent.clear();
        }
    }
}
