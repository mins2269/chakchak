package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.analysis.AiCallBudget;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AiCallBudgetTests {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    /** 시험에서 시각을 옮길 수 있는 시계 */
    static class MutableClock extends Clock {
        Instant now;

        MutableClock(String instant) {
            this.now = Instant.parse(instant);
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
    void 한도까지만_쓸_수_있다() {
        AiCallBudget budget = new AiCallBudget(3, PACIFIC, new MutableClock("2026-12-03T12:00:00Z"));

        assertThat(budget.remaining()).isEqualTo(3);
        assertThat(budget.tryAcquire()).isTrue();
        assertThat(budget.tryAcquire()).isTrue();
        assertThat(budget.tryAcquire()).isTrue();
        assertThat(budget.tryAcquire()).isFalse();
        assertThat(budget.tryAcquire()).isFalse();

        assertThat(budget.used()).isEqualTo(3);
        assertThat(budget.remaining()).isZero();
    }

    @Test
    void 태평양_시간_자정에_새로_센다() {
        MutableClock clock = new MutableClock("2026-12-02T07:59:59Z");
        AiCallBudget budget = new AiCallBudget(1, PACIFIC, clock);
        assertThat(budget.tryAcquire()).isTrue();

        // 서울은 이미 12/2 오후지만, 태평양 시간으로는 12/1 23:59:59
        assertThat(budget.tryAcquire()).isFalse();

        clock.now = Instant.parse("2026-12-02T08:00:00Z");
        assertThat(budget.remaining()).isEqualTo(1);
        assertThat(budget.tryAcquire()).isTrue();
        assertThat(budget.tryAcquire()).isFalse();
    }

    @Test
    void 한도가_0이면_쓸_수_없고_음수는_거절한다() {
        assertThat(new AiCallBudget(0, PACIFIC, Clock.systemUTC()).tryAcquire()).isFalse();
        assertThatThrownBy(() -> new AiCallBudget(-1, PACIFIC, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
