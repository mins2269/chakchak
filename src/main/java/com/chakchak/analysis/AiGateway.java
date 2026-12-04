package com.chakchak.analysis;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AI 호출의 관문. 호출마다 분당 간격을 지키고 하루 한도를 쓰며, 일시 오류는 정해진 횟수까지 다시 호출한다.
 * 다시 호출하는 것도 분당·하루 한도에 포함한다. 사용자의 '재시도 1회'에는 세지 않는다.
 */
@Component
public class AiGateway {

    private final AiClassifier classifier;
    private final AiCallBudget budget;
    private final AiRateLimiter rateLimiter;
    private final int maxAttempts;
    private final Duration retryDelay;

    public AiGateway(AiClassifier classifier, AiCallBudget budget, AiRateLimiter rateLimiter,
                     @Value("${app.ai.max-attempts:3}") int maxAttempts,
                     @Value("${app.ai.retry-delay:2s}") Duration retryDelay) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("호출 횟수는 1 이상이어야 합니다.");
        }
        this.classifier = classifier;
        this.budget = budget;
        this.rateLimiter = rateLimiter;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
    }

    /**
     * @return 응답 JSON 원문
     * @throws AiBudgetExceededException 오늘 한도를 다 썼다.
     * @throws AiRateLimitedException    요청이 많다는 응답(429)이 계속됐다.
     * @throws AiException               모든 호출이 실패했다.
     */
    public String call(AiRequest request) {
        return call(request, () -> true, () -> {
        });
    }

    /**
     * @param stillAllowed 보내도 되는지. 분당 간격을 기다린 뒤와 다시 호출할 때마다 확인한다.
     * @param onSend       실제로 보내기 바로 전에 부른다. 다시 호출할 때도 부른다.
     * @throws AiSendCancelledException 보내기 직전에 더는 보낼 수 없게 됐다. 호출 수에 세지 않는다.
     */
    public String call(AiRequest request, BooleanSupplier stillAllowed, Runnable onSend) {
        AiTransientException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            // 한도가 이미 끝났으면 기다리지 않고 멈춘다. 기다린 뒤에 다시 확인하고 한 번을 쓴다.
            if (budget.remaining() <= 0) {
                throw new AiBudgetExceededException();
            }
            rateLimiter.acquire();
            if (!stillAllowed.getAsBoolean()) {
                throw new AiSendCancelledException();
            }
            if (!budget.tryAcquire()) {
                throw new AiBudgetExceededException();
            }
            onSend.run();
            try {
                return classifier.classify(request);
            } catch (AiTransientException e) {
                last = e;
                if (attempt < maxAttempts) {
                    pause();
                }
            }
        }
        throw last;
    }

    private void pause() {
        if (retryDelay.isZero() || retryDelay.isNegative()) {
            return;
        }
        try {
            Thread.sleep(retryDelay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("AI 호출이 중단되었습니다.");
        }
    }
}
