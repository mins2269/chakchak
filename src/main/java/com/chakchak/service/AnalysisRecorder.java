package com.chakchak.service;

import com.chakchak.analysis.AiSuggestion;
import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.repository.AnalysisResultRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 스크린샷당 하나인 분석 결과를 새 결과로 바꿔 저장한다. 호출하는 쪽의 트랜잭션 안에서 쓴다. */
@Component
@RequiredArgsConstructor
class AnalysisRecorder {

    private final AnalysisResultRepository analysisResultRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    void suggestion(Screenshot screenshot, Category category, AiSuggestion suggestion, Instant now) {
        String tags = String.join(",", suggestion.tags());
        analysisResultRepository.findById(screenshot.getId()).ifPresentOrElse(
                result -> result.suggest(category, suggestion.title(), tags, suggestion.expiryDate(),
                        suggestion.evidence(), now),
                () -> analysisResultRepository.save(AnalysisResult.suggested(screenshot, category,
                        suggestion.title(), tags, suggestion.expiryDate(), suggestion.evidence(), now)));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void failure(Screenshot screenshot, AnalysisFailureReason reason, Instant now) {
        analysisResultRepository.findById(screenshot.getId()).ifPresentOrElse(
                result -> result.fail(reason, now),
                () -> analysisResultRepository.save(AnalysisResult.failed(screenshot, reason, now)));
    }
}
