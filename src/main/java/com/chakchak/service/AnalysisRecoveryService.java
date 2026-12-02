package com.chakchak.service;

import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.repository.ScreenshotRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 멈춘 분석을 실패(시간 초과)로 바꾼다. 분석 요청 횟수는 바꾸지 않는다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalysisRecoveryService {

    private final ScreenshotRepository screenshotRepository;
    private final AnalysisRecorder recorder;
    private final TransactionTemplate transactionTemplate;

    /** 요청한 지 limit이 지난 분석 중 항목을 실패 처리한다. */
    public int recoverStalled(Instant now, Duration limit) {
        List<Screenshot> candidates = screenshotRepository.findAllByStatus(ScreenshotStatus.ANALYZING);
        int recovered = 0;
        for (Screenshot candidate : candidates) {
            Long id = candidate.getId();
            Long userId = candidate.getUser().getId();
            Boolean failed = transactionTemplate.execute(status -> screenshotRepository.findForUpdate(id, userId)
                    .filter(screenshot -> screenshot.isAnalysisStalled(now, limit)
                            && screenshot.getAnalysisRequestId() != null)
                    .map(screenshot -> {
                        recorder.failure(screenshot, AnalysisFailureReason.TIMEOUT, now);
                        screenshot.failAnalysis(screenshot.getAnalysisRequestId());
                        return true;
                    })
                    .orElse(false));
            if (Boolean.TRUE.equals(failed)) {
                recovered++;
            }
        }
        return recovered;
    }

    /** 서버를 다시 시작하면 처리 대기열이 사라지므로 남은 분석 중 항목은 모두 실패 처리한다. */
    public int recoverAll() {
        return recoverStalled(Instant.now(), Duration.ZERO);
    }
}
