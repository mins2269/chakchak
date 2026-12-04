package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 설정의 AI 분석 동의 */
@Service
@RequiredArgsConstructor
public class AiConsentService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final AnalysisResultRepository analysisResultRepository;

    @Transactional(readOnly = true)
    public boolean hasAgreed(Long userId) {
        return userRepository.findById(userId).orElseThrow().hasAgreedToAi();
    }

    @Transactional
    public void agree(Long userId) {
        userRepository.findByIdForUpdate(userId).orElseThrow().agreeToAi(Instant.now());
    }

    /**
     * 동의를 철회한다. 추출한 글자와 적용하지 않은 AI 제안을 지우고, 적용한 제안은 근거 문장만 지운다.
     * 검토 대기와 분석 중은 미정리로 돌린다. 적용한 정보, 분석 실패 상태와 기록, 재시도 횟수, 임시 저장, '나중에'는 유지한다.
     */
    @Transactional
    public void withdraw(Long userId) {
        // 사용자, 스크린샷의 순서로 잠근다. 결과는 잠근 뒤에 읽는다.
        User user = userRepository.findByIdForUpdate(userId).orElseThrow();
        List<Screenshot> screenshots = screenshotRepository.findAllByUserIdForUpdate(userId);
        user.withdrawAi();
        screenshots.forEach(screenshot -> {
            screenshot.discardAnalysis();
            screenshot.clearExtractedText();
        });
        for (AnalysisResult result : analysisResultRepository
                .findAllByScreenshotIdIn(screenshots.stream().map(Screenshot::getId).toList())) {
            if (result.isReusable()) {
                analysisResultRepository.delete(result);
            } else if (result.isApplied()) {
                result.discardEvidence();
            }
        }
    }
}
