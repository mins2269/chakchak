package com.chakchak.service;

import com.chakchak.analysis.AiCallBudget;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisItem;
import com.chakchak.dto.AnalysisItemState;
import com.chakchak.dto.AnalysisRequestResult;
import com.chakchak.dto.AnalysisSelect;
import com.chakchak.dto.AnalysisTask;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** AI 모드: 대상 선택과 분석 요청. 분석 처리는 이 서비스가 하지 않는다. */
@Service
@RequiredArgsConstructor
public class AnalysisRequestService {

    public static final int MAX_ITEMS = 20;
    private static final List<ScreenshotStatus> LISTED = List.of(
            ScreenshotStatus.UNORGANIZED, ScreenshotStatus.ANALYSIS_FAILED, ScreenshotStatus.REVIEW_PENDING);

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final AnalysisResultRepository analysisResultRepository;
    private final AnalysisDispatcher analysisDispatcher;
    private final AiCallBudget aiCallBudget;
    private final TransactionTemplate transactionTemplate;

    /**
     * 선택 화면에 보여줄 항목. 오래된 순이다. 분석 중인 항목은 장수만 알려준다.
     *
     * @param later true면 '나중에' 폴더, false면 홈의 미정리 폴더
     */
    @Transactional(readOnly = true)
    public AnalysisSelect open(Long userId, boolean later) {
        List<Screenshot> targets = screenshotRepository
                .findAllByUserIdAndLaterAndStatusInOrderByUploadedAtAscIdAsc(userId, later, LISTED);
        Map<Long, AnalysisResult> results = resultsOf(targets);
        List<AnalysisItem> items = targets.stream()
                .map(screenshot -> new AnalysisItem(screenshot.getId(), screenshot.getTakenOn(),
                        stateOf(screenshot, results.get(screenshot.getId()))))
                .toList();
        boolean agreed = userRepository.findById(userId).orElseThrow().hasAgreedToAi();
        int analyzing = (int) screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.ANALYZING);
        return new AnalysisSelect(items, analyzing, agreed, MAX_ITEMS);
    }

    /**
     * 선택한 스크린샷을 AI 모드로 보낸다. 하나라도 보낼 수 없으면 아무것도 바꾸지 않는다.
     * 기존 제안이 있는 항목은 AI를 부르지 않고 검토 대기로 올리며, {@link #MAX_ITEMS}장에 포함한다.
     *
     * @param agreed 이번 요청에서 AI 분석에 동의했는지. 이미 동의했으면 쓰지 않는다.
     * @throws AiConsentRequiredException 동의하지 않았고 이번에도 동의하지 않았다.
     * @throws AnalysisRequestException   선택이 없거나 많고, 항목의 상태가 바뀌었거나 다른 사용자의 항목이다.
     */
    public AnalysisRequestResult request(Long userId, List<Long> screenshotIds, boolean agreed) {
        if (screenshotIds == null || screenshotIds.isEmpty()) {
            throw new AnalysisRequestException("분석할 스크린샷을 선택해 주세요.");
        }
        if (screenshotIds.stream().distinct().count() != screenshotIds.size()) {
            throw new AnalysisRequestException("같은 스크린샷이 여러 번 선택되었습니다. 다시 선택해 주세요.");
        }
        if (screenshotIds.size() > MAX_ITEMS) {
            throw new AnalysisRequestException("한 번에 최대 " + MAX_ITEMS + "장까지 분석할 수 있어요.");
        }
        // 동의는 따로 확정해, 뒤의 확인에서 실패해도 동의를 다시 묻지 않는다.
        Boolean consented = transactionTemplate.execute(status -> {
            User user = userRepository.findByIdForUpdate(userId).orElseThrow();
            if (user.hasAgreedToAi()) {
                return true;
            }
            if (!agreed) {
                return false;
            }
            user.agreeToAi(Instant.now());
            return true;
        });
        if (!Boolean.TRUE.equals(consented)) {
            throw new AiConsentRequiredException();
        }
        return transactionTemplate.execute(status -> {
            userRepository.findByIdForUpdate(userId).orElseThrow();
            // 잠금 순서를 id로 고정한다.
            List<Screenshot> screenshots = screenshotIds.stream()
                    .sorted()
                    .map(id -> screenshotRepository.findForUpdate(id, userId)
                            .orElseThrow(AnalysisRequestException::changed))
                    .toList();
            Map<Long, AnalysisResult> results = resultsOf(screenshots);
            if (screenshots.stream().anyMatch(s -> !s.canRequestAnalysis(results.get(s.getId())))) {
                throw AnalysisRequestException.changed();
            }
            // 오늘 남은 호출이 새로 분석할 장수보다 적으면 시작하지 않는다. (재호출은 처리하면서 따로 센다.)
            long needAi = screenshots.stream()
                    .filter(s -> results.get(s.getId()) == null || !results.get(s.getId()).isReusable())
                    .count();
            if (aiCallBudget.remaining() < needAi) {
                throw new AnalysisRequestException(
                        "오늘은 AI 분석 호출 한도가 부족해요. 사용자 모드로 정리하거나 내일 다시 시도해 주세요.");
            }
            Instant now = Instant.now();
            List<AnalysisTask> tasks = new ArrayList<>();
            int reviewReady = 0;
            // 오래된 것부터 처리한다.
            for (Screenshot screenshot : screenshots.stream()
                    .sorted(Comparator.comparing(Screenshot::getUploadedAt).thenComparing(Screenshot::getId))
                    .toList()) {
                String requestId = UUID.randomUUID().toString();
                if (screenshot.requestAnalysis(results.get(screenshot.getId()), requestId, now)) {
                    tasks.add(new AnalysisTask(screenshot.getId(), requestId));
                } else {
                    reviewReady++;
                }
            }
            dispatchAfterCommit(tasks);
            return new AnalysisRequestResult(tasks, reviewReady);
        });
    }

    /** 커밋된 뒤에 처리를 시작한다. 커밋하지 않고 끝나면(롤백) 처리하지 않는다. */
    private void dispatchAfterCommit(List<AnalysisTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    analysisDispatcher.dispatch(tasks);
                }
            });
        } else {
            analysisDispatcher.dispatch(tasks);
        }
    }

    private AnalysisItemState stateOf(Screenshot screenshot, AnalysisResult result) {
        if (!screenshot.canRequestAnalysis(result)) {
            return result != null && result.isFailure() ? AnalysisItemState.FAILED_FINAL : AnalysisItemState.UNAVAILABLE;
        }
        if (result != null && result.isReusable()) {
            return AnalysisItemState.HAS_SUGGESTION;
        }
        return result != null && result.isFailure() ? AnalysisItemState.RETRYABLE : AnalysisItemState.NEW;
    }

    private Map<Long, AnalysisResult> resultsOf(List<Screenshot> screenshots) {
        return analysisResultRepository.findAllByScreenshotIdIn(screenshots.stream().map(Screenshot::getId).toList())
                .stream()
                .collect(Collectors.toMap(AnalysisResult::getScreenshotId, Function.identity()));
    }
}
