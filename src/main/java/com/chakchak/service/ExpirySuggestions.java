package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 만료일 칸을 미리 채울 때 쓰는 AI 분석 결과. AI 분석에 동의하지 않았으면 아무것도 쓰지 않는다. */
@Component
@RequiredArgsConstructor
class ExpirySuggestions {

    private final UserRepository userRepository;
    private final AnalysisResultRepository analysisResultRepository;

    Map<Long, AnalysisResult> find(Long userId, List<Long> screenshotIds) {
        if (screenshotIds.isEmpty() || !userRepository.findById(userId).orElseThrow().hasAgreedToAi()) {
            return Map.of();
        }
        return analysisResultRepository.findAllByScreenshotIdIn(screenshotIds).stream()
                .collect(Collectors.toMap(AnalysisResult::getScreenshotId, Function.identity()));
    }
}
