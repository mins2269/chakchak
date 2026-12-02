package com.chakchak.service;

import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 시작할 때 한 번, 이후 주기적으로 멈춘 분석을 정리한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnalysisRecoveryScheduler {

    private final AnalysisRecoveryService recoveryService;

    @Value("${app.analysis.stall-timeout:15m}")
    private Duration stallTimeout;

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        int recovered = recoveryService.recoverAll();
        if (recovered > 0) {
            log.warn("서버를 다시 시작해 분석 중이던 {}장을 실패로 바꿨습니다.", recovered);
        }
    }

    @Scheduled(fixedDelayString = "${app.analysis.stall-check-interval:PT1M}",
            initialDelayString = "${app.analysis.stall-check-interval:PT1M}")
    public void checkStalled() {
        int recovered = recoveryService.recoverStalled(Instant.now(), stallTimeout);
        if (recovered > 0) {
            log.warn("멈춘 분석 {}장을 실패로 바꿨습니다.", recovered);
        }
    }
}
