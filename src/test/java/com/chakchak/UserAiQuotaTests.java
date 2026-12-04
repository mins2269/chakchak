package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.analysis.UserAiQuota;
import org.junit.jupiter.api.Test;

class UserAiQuotaTests {

    @Test
    void 같은_사진은_하루에_한_번만_세고_사용자마다_따로_센다() {
        UserAiQuota quota = new UserAiQuota(20, new AiCallBudgetTests.MutableClock("2026-12-04T03:00:00Z"));

        quota.recordSent(1L, 10L);
        quota.recordSent(1L, 10L);
        quota.recordSent(1L, 11L);
        quota.recordSent(2L, 20L);

        assertThat(quota.sentToday(1L)).containsExactlyInAnyOrder(10L, 11L);
        assertThat(quota.sentToday(2L)).containsExactly(20L);
        assertThat(quota.sentToday(3L)).isEmpty();
    }

    @Test
    void 서울_자정에_새로_센다() {
        // 서울 2026-12-04 23:59:59
        AiCallBudgetTests.MutableClock clock = new AiCallBudgetTests.MutableClock("2026-12-04T14:59:59Z");
        UserAiQuota quota = new UserAiQuota(20, clock);
        quota.recordSent(1L, 10L);
        assertThat(quota.sentToday(1L)).hasSize(1);

        clock.now = clock.now.plusSeconds(1);

        assertThat(quota.sentToday(1L)).isEmpty();
    }
}
