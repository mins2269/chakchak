package com.chakchak.service;

import com.chakchak.dto.AnalysisTask;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/** 요청을 한 번에 하나씩 순서대로 처리한다. 실행 스레드는 하나이므로 모든 사용자의 분석이 순차로 처리된다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnalysisWorker implements AnalysisDispatcher {

    private final AnalysisProcessService processService;

    @Override
    @Async("analysisExecutor")
    public void dispatch(List<AnalysisTask> tasks) {
        for (AnalysisTask task : tasks) {
            try {
                processService.process(task.screenshotId(), task.requestId());
            } catch (RuntimeException e) {
                // 한 장이 실패해도 나머지를 계속 처리한다.
                log.error("분석 작업을 처리하지 못했습니다. screenshotId={}, 종류={}",
                        task.screenshotId(), e.getClass().getSimpleName());
            }
        }
    }
}
