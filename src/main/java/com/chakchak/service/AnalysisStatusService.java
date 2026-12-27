package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.AnalysisProgress;
import com.chakchak.dto.AnalysisStatus;
import com.chakchak.dto.AnalysisStatusItem;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.ScreenshotRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 분석 상태 조회. 본인의 스크린샷만 보인다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnalysisStatusService {

    static final int MAX_ITEMS = 50;

    private final ScreenshotRepository screenshotRepository;
    private final AnalysisResultRepository analysisResultRepository;

    /** 다른 사용자의 항목이나 없는 항목은 결과에 넣지 않는다. 요청한 순서를 지킨다. */
    public AnalysisStatus status(Long userId, List<Long> screenshotIds) {
        List<Long> ids = screenshotIds.stream().distinct().limit(MAX_ITEMS).toList();
        Map<Long, Screenshot> screenshots = screenshotRepository.findAllByUserIdAndIdIn(userId, ids).stream()
                .collect(Collectors.toMap(Screenshot::getId, Function.identity()));
        Map<Long, AnalysisResult> results = analysisResultRepository.findAllByScreenshotIdIn(screenshots.keySet())
                .stream().collect(Collectors.toMap(AnalysisResult::getScreenshotId, Function.identity()));

        List<AnalysisStatusItem> items = ids.stream()
                .filter(screenshots::containsKey)
                .map(id -> toItem(screenshots.get(id), results.get(id)))
                .toList();
        return new AnalysisStatus(items, count(items, AnalysisProgress.ANALYZING),
                count(items, AnalysisProgress.REVIEW_READY), count(items, AnalysisProgress.FAILED));
    }

    private AnalysisStatusItem toItem(Screenshot screenshot, AnalysisResult result) {
        if (screenshot.getStatus() == ScreenshotStatus.ANALYZING) {
            return new AnalysisStatusItem(screenshot.getId(), AnalysisProgress.ANALYZING, "분석 중이에요.", false);
        }
        if (screenshot.getStatus() == ScreenshotStatus.REVIEW_PENDING) {
            return new AnalysisStatusItem(screenshot.getId(), AnalysisProgress.REVIEW_READY, "확인할 수 있어요.", false);
        }
        if (screenshot.getStatus() == ScreenshotStatus.ANALYSIS_FAILED) {
            return new AnalysisStatusItem(screenshot.getId(), AnalysisProgress.FAILED, failureMessage(screenshot, result),
                    screenshot.canRequestAnalysis(result));
        }
        return new AnalysisStatusItem(screenshot.getId(), AnalysisProgress.OTHER, "", false);
    }

    private String failureMessage(Screenshot screenshot, AnalysisResult result) {
        AnalysisFailureReason reason = result == null ? null : result.getFailureReason();
        if (reason == AnalysisFailureReason.NO_TEXT) {
            return "글자를 찾지 못했어요. 직접 정리해 주세요.";
        }
        if (reason == AnalysisFailureReason.RATE_LIMITED) {
            return "요청이 많아 분석하지 못했어요. 잠시 후 다시 시도하거나 직접 정리해 주세요.";
        }
        if (reason == AnalysisFailureReason.DAILY_LIMIT) {
            return "오늘 AI 분석 한도에 도달했어요. 내일 다시 시도하거나 직접 정리해 주세요.";
        }
        return screenshot.canRequestAnalysis(result)
                ? "분석에 실패했어요. 다시 분석하거나 직접 정리할 수 있어요."
                : "분석에 실패했어요. 직접 정리해 주세요.";
    }

    private static int count(List<AnalysisStatusItem> items, AnalysisProgress progress) {
        return (int) items.stream().filter(item -> item.progress() == progress).count();
    }
}
