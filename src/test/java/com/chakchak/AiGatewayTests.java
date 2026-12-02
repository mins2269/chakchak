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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** AI 호출의 재호출과 하루 한도. 모든 호출은 가짜 분류기로 한다. */
class AiGatewayTests {

    private static final AiRequest REQUEST = new AiRequest("글자", List.of("쿠폰"), LocalDate.of(2026, 12, 3));

    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void 일시_오류는_다시_호출하고_재호출도_하루_한도에_센다() {
        AiCallBudget budget = budget(10);
        AiGateway gateway = gateway(budget, 3, request -> {
            if (calls.incrementAndGet() < 3) {
                throw new AiTransientException("503");
            }
            return "{}";
        });

        assertThat(gateway.call(REQUEST)).isEqualTo("{}");

        assertThat(calls).hasValue(3);
        assertThat(budget.used()).isEqualTo(3);
    }

    @Test
    void 모두_일시_오류면_정해진_횟수만_호출하고_모두_센다() {
        AiCallBudget budget = budget(10);
        AiGateway gateway = gateway(budget, 3, request -> {
            calls.incrementAndGet();
            throw new AiTransientException("429");
        });

        assertThatThrownBy(() -> gateway.call(REQUEST)).isInstanceOf(AiTransientException.class);

        assertThat(calls).hasValue(3);
        assertThat(budget.used()).isEqualTo(3);
    }

    @Test
    void 다시_해도_같은_오류는_한_번만_호출한다() {
        AiCallBudget budget = budget(10);
        AiGateway gateway = gateway(budget, 3, request -> {
            calls.incrementAndGet();
            throw new AiException("400");
        });

        assertThatThrownBy(() -> gateway.call(REQUEST))
                .isInstanceOf(AiException.class)
                .isNotInstanceOf(AiTransientException.class);

        assertThat(calls).hasValue(1);
        assertThat(budget.used()).isEqualTo(1);
    }

    @Test
    void 한도를_다_쓰면_호출하지_않는다() {
        AiCallBudget budget = budget(0);
        AiGateway gateway = gateway(budget, 3, request -> {
            calls.incrementAndGet();
            return "{}";
        });

        assertThatThrownBy(() -> gateway.call(REQUEST)).isInstanceOf(AiBudgetExceededException.class);

        assertThat(calls).hasValue(0);
    }

    @Test
    void 재호출_도중_한도가_끝나면_거기서_멈춘다() {
        AiCallBudget budget = budget(2);
        AiGateway gateway = gateway(budget, 3, request -> {
            calls.incrementAndGet();
            throw new AiTransientException("503");
        });

        assertThatThrownBy(() -> gateway.call(REQUEST)).isInstanceOf(AiBudgetExceededException.class);

        assertThat(calls).hasValue(2);
        assertThat(budget.used()).isEqualTo(2);
        assertThat(budget.remaining()).isZero();
    }

    @Test
    void 호출_횟수는_1_이상이어야_한다() {
        assertThatThrownBy(() -> gateway(budget(1), 0, request -> "{}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AiCallBudget budget(int limit) {
        return new AiCallBudget(limit, ZoneId.of("America/Los_Angeles"), Clock.systemUTC());
    }

    private static AiGateway gateway(AiCallBudget budget, int maxAttempts, AiClassifier classifier) {
        return new AiGateway(classifier, budget, new AiRateLimiter(1000, Clock.systemUTC(), duration -> {
        }), maxAttempts, Duration.ZERO);
    }
}
