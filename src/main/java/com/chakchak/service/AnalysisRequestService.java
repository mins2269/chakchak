package com.chakchak.service;

import com.chakchak.analysis.AiCallBudget;
import com.chakchak.analysis.UserAiQuota;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisItem;
import com.chakchak.dto.AnalysisItemState;
import com.chakchak.dto.AnalysisPlan;
import com.chakchak.dto.AnalysisRequestResult;
import com.chakchak.dto.AnalysisSelect;
import com.chakchak.dto.AnalysisTask;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    public static final String USER_LIMIT_MESSAGE =
            "오늘 AI 분석 한도를 다 썼어요. 직접 정리하거나 내일 다시 이용해 주세요.";
    private static final List<ScreenshotStatus> LISTED = List.of(
            ScreenshotStatus.UNORGANIZED, ScreenshotStatus.ANALYSIS_FAILED, ScreenshotStatus.REVIEW_PENDING);

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final AnalysisResultRepository analysisResultRepository;
    private final AnalysisDispatcher analysisDispatcher;
    private final AiCallBudget aiCallBudget;
    private final UserAiQuota userAiQuota;
    private final TransactionTemplate transactionTemplate;

    /**
     * 선택 화면에 보여줄 항목. 오래된 순이다. 분석 중인 항목은 장수만 알려준다.
     *
     * @param later true면 '나중에' 폴더, false면 홈의 미정리 폴더
     */
    @Transactional(readOnly = true)
    public AnalysisSelect open(Long userId, boolean later) {
        List<Screenshot> targets = later
                ? screenshotRepository.findAllByUserIdAndLaterAndStatusInOrderByUploadedAtAscIdAsc(userId, true, LISTED)
                : screenshotRepository.findAllByUserIdAndStatusInOrderByUploadedAtAscIdAsc(userId, LISTED);
        Map<Long, AnalysisResult> results = resultsOf(targets);
        Set<Long> sentToday = userAiQuota.sentToday(userId);
        List<AnalysisItem> items = targets.stream()
                .map(screenshot -> {
                    AnalysisItemState state = stateOf(screenshot, results.get(screenshot.getId()));
                    boolean counted = state.isSelectable()
                            && usesQuota(screenshot, results.get(screenshot.getId()), sentToday);
                    return new AnalysisItem(screenshot.getId(), screenshot.getTakenOn(), state, counted);
                })
                .toList();
        boolean agreed = userRepository.findById(userId).orElseThrow().hasAgreedToAi();
        int analyzing = (int) screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.ANALYZING);
        int pending = (int) screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.REVIEW_PENDING);
        return new AnalysisSelect(items, analyzing, pending, agreed, MAX_ITEMS, remainingToday(userId, sentToday),
                userAiQuota.dailyLimit(), USER_LIMIT_MESSAGE);
    }

    /**
     * 고른 사진 가운데 지금 AI로 보낼 수 있는 것. 오래 올린 순서로 한 번의 장수와 오늘 남은 장수까지만 담는다.
     * 본인의 것이 아닌 id는 대상에 없으므로 빠진다. 실제 요청은 {@link #request}가 다시 확인한다.
     */
    @Transactional(readOnly = true)
    public AnalysisPlan plan(Long userId, List<Long> screenshotIds) {
        Set<Long> wanted = new HashSet<>(screenshotIds);
        List<Screenshot> targets = screenshotRepository
                .findAllByUserIdAndStatusInOrderByUploadedAtAscIdAsc(userId, LISTED).stream()
                .filter(screenshot -> wanted.contains(screenshot.getId()))
                .toList();
        Map<Long, AnalysisResult> results = resultsOf(targets);
        Set<Long> sentToday = userAiQuota.sentToday(userId);
        int remaining = remainingToday(userId, sentToday);
        int left = remaining;
        List<Long> chosen = new ArrayList<>();
        for (Screenshot screenshot : targets) {
            AnalysisResult result = results.get(screenshot.getId());
            if (chosen.size() == MAX_ITEMS) {
                break;
            }
            if (!screenshot.canRequestAnalysis(result)) {
                continue;
            }
            if (usesQuota(screenshot, result, sentToday)) {
                if (left == 0) {
                    continue;
                }
                left--;
            }
            chosen.add(screenshot.getId());
        }
        return new AnalysisPlan(screenshotIds.size(), chosen, remaining, MAX_ITEMS);
    }

    /**
     * 선택한 스크린샷을 AI 모드로 보낸다. 하나라도 보낼 수 없으면 아무것도 바꾸지 않는다.
     * 기존 제안이 있는 항목은 AI를 부르지 않고 검토 대기로 올리며, {@link #MAX_ITEMS}장에 포함한다.
     *
     * @param agreed 이번 요청에서 AI 분석에 동의했는지. 이미 동의했으면 쓰지 않는다.
     * @throws AiConsentRequiredException 동의하지 않았고 이번에도 동의하지 않았다.
     * @throws AnalysisRequestException   선택이 없거나 많고, 오늘 남은 장수를 넘고, 항목의 상태가 바뀌었거나 다른 사용자의 항목이다.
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
            // 1인당 하루 한도. 사용자 행을 잠갔으므로 같은 사용자의 요청이 겹쳐도 넘지 않는다.
            Set<Long> sentToday = userAiQuota.sentToday(userId);
            long newPhotos = screenshots.stream().filter(s -> usesQuota(s, results.get(s.getId()), sentToday)).count();
            if (newPhotos > remainingToday(userId, sentToday)) {
                throw new AnalysisRequestException(USER_LIMIT_MESSAGE);
            }
            // 오늘 남은 호출이 새로 분석할 장수보다 적으면 시작하지 않는다. (재호출은 처리하면서 따로 센다.)
            long needAi = screenshots.stream()
                    .filter(s -> results.get(s.getId()) == null || !results.get(s.getId()).isReusable())
                    .count();
            if (aiCallBudget.remaining() < needAi) {
                throw new AnalysisRequestException(
                        "오늘은 AI 분석 호출 한도가 부족해요. 직접 정리하거나 내일 다시 시도해 주세요.");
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

    /**
     * 분석 취소. 결과를 버리고 미정리로 되돌린다. 늦게 도착한 응답은 요청 식별값이 달라 버려진다.
     * 이미 AI에 보낸 사진은 오늘 한도에서 빠진 채로 남고, 아직 보내지 않은 사진은 세지 않는다.
     * 본인의 것이 아닌 id는 건너뛴다.
     */
    public void cancel(Long userId, List<Long> screenshotIds) {
        transactionTemplate.executeWithoutResult(status -> {
            userRepository.findByIdForUpdate(userId).orElseThrow();
            screenshotIds.stream().distinct().sorted().limit(MAX_ITEMS)
                    .forEach(id -> screenshotRepository.findForUpdate(id, userId)
                            .ifPresent(Screenshot::discardAnalysis));
        });
    }

    /** 오늘 보낸 사진과 보내기를 기다리는(분석 중) 사진을 뺀 장수. 보내지 않고 끝나면 다시 늘어난다. */
    private int remainingToday(Long userId, Set<Long> sentToday) {
        Set<Long> taken = new HashSet<>(sentToday);
        taken.addAll(screenshotRepository.findIdsByUserIdAndStatus(userId, ScreenshotStatus.ANALYZING));
        return Math.max(0, userAiQuota.dailyLimit() - taken.size());
    }

    /** 보내면 오늘 장수가 늘어나는 사진. 기존 제안을 쓰거나 오늘 이미 센 사진은 늘지 않는다. */
    private static boolean usesQuota(Screenshot screenshot, AnalysisResult result, Set<Long> sentToday) {
        return (result == null || !result.isReusable()) && !sentToday.contains(screenshot.getId());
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
