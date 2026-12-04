package com.chakchak.service;

import com.chakchak.analysis.AiBudgetExceededException;
import com.chakchak.analysis.AiException;
import com.chakchak.analysis.AiGateway;
import com.chakchak.analysis.AiRateLimitedException;
import com.chakchak.analysis.AiRequest;
import com.chakchak.analysis.AiSendCancelledException;
import com.chakchak.analysis.AiResponseParser;
import com.chakchak.analysis.AiSuggestion;
import com.chakchak.analysis.InvalidAiResponseException;
import com.chakchak.analysis.OcrService;
import com.chakchak.analysis.SensitiveTextMasker;
import com.chakchak.analysis.UserAiQuota;
import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.ScreenshotRepository;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 스크린샷 하나의 분석: OCR → 민감 번호 가리기 → AI → 검증 → 저장.
 * OCR과 AI 호출은 트랜잭션 밖에서 하고, 앞뒤의 확인과 저장은 짧은 트랜잭션으로 한다.
 * AI 동의는 시작할 때, 전송 직전, 저장 직전에 확인한다. 요청 식별값이 현재 요청과 다르면(늦게 도착한 응답) 버린다.
 * 읽은 글자와 AI 응답은 로그에 남기지 않는다.
 */
@Slf4j
@Service
public class AnalysisProcessService {

    /** AI에 보내는 글자의 최대 글자 수 */
    static final int MAX_AI_TEXT_LENGTH = 6000;

    private final ScreenshotRepository screenshotRepository;
    private final CategoryRepository categoryRepository;
    private final AnalysisRecorder recorder;
    private final FileStorage fileStorage;
    private final OcrService ocrService;
    private final AiGateway aiGateway;
    private final UserAiQuota userAiQuota;
    private final TransactionTemplate transactionTemplate;
    private final int minTextLength;

    public AnalysisProcessService(ScreenshotRepository screenshotRepository, CategoryRepository categoryRepository,
                                  AnalysisRecorder recorder, FileStorage fileStorage, OcrService ocrService,
                                  AiGateway aiGateway, UserAiQuota userAiQuota,
                                  TransactionTemplate transactionTemplate,
                                  @Value("${app.analysis.min-text-length:10}") int minTextLength) {
        this.screenshotRepository = screenshotRepository;
        this.categoryRepository = categoryRepository;
        this.recorder = recorder;
        this.fileStorage = fileStorage;
        this.ocrService = ocrService;
        this.aiGateway = aiGateway;
        this.userAiQuota = userAiQuota;
        this.transactionTemplate = transactionTemplate;
        this.minTextLength = minTextLength;
    }

    private record Prepared(Long userId, Path imagePath, List<String> categoryNames) {
    }

    private enum Next {
        CONTINUE, STOP
    }

    /** 어떤 오류가 나도 분석 중으로 남지 않게 실패로 바꾼다. 예외를 던지지 않는다. */
    public void process(Long screenshotId, String requestId) {
        try {
            run(screenshotId, requestId);
        } catch (RuntimeException e) {
            // 예외 메시지와 원인에는 글자가 들어갈 수 있어 종류만 남긴다.
            log.error("분석 처리 중 오류가 났습니다. screenshotId={}, 종류={}", screenshotId, e.getClass().getSimpleName());
            fail(screenshotId, requestId, AnalysisFailureReason.AI_FAILED);
        }
    }

    private void run(Long screenshotId, String requestId) {
        Prepared prepared = inTransaction(() -> prepare(screenshotId, requestId));
        if (prepared == null) {
            return;
        }

        String text;
        try {
            text = ocrService.extract(prepared.imagePath());
        } catch (RuntimeException e) {
            fail(screenshotId, requestId, AnalysisFailureReason.OCR_FAILED);
            return;
        }

        // 전송 직전 확인과 추출 글자 저장
        if (inTransaction(() -> acceptText(screenshotId, requestId, text)) == Next.STOP) {
            return;
        }

        String sent = truncate(SensitiveTextMasker.mask(text));
        String raw;
        try {
            raw = aiGateway.call(new AiRequest(sent, prepared.categoryNames(), LocalDate.now(Screenshot.ZONE)),
                    () -> maySend(screenshotId, requestId),
                    () -> userAiQuota.recordSent(prepared.userId(), screenshotId));
        } catch (AiSendCancelledException e) {
            inTransaction(() -> cancel(screenshotId, requestId));
            return;
        } catch (AiRateLimitedException e) {
            fail(screenshotId, requestId, AnalysisFailureReason.RATE_LIMITED);
            return;
        } catch (AiBudgetExceededException e) {
            fail(screenshotId, requestId, AnalysisFailureReason.DAILY_LIMIT);
            return;
        } catch (AiException e) {
            fail(screenshotId, requestId, AnalysisFailureReason.AI_FAILED);
            return;
        }
        AiSuggestion suggestion;
        try {
            suggestion = AiResponseParser.parse(raw, sent, prepared.categoryNames());
        } catch (InvalidAiResponseException e) {
            fail(screenshotId, requestId, AnalysisFailureReason.INVALID_RESPONSE);
            return;
        }
        inTransaction(() -> save(screenshotId, requestId, suggestion));
    }

    /** 현재 요청이고 AI에 동의했을 때만 시작한다. 동의가 없으면 미정리로 되돌린다. */
    private Prepared prepare(Long screenshotId, String requestId) {
        Screenshot screenshot = screenshotRepository.findByIdForUpdate(screenshotId).orElse(null);
        if (screenshot == null || !screenshot.isCurrentAnalysis(requestId)) {
            return null;
        }
        if (!screenshot.getUser().hasAgreedToAi()) {
            discard(screenshot);
            return null;
        }
        List<String> categoryNames = categoryRepository.findAllByUserIdOrderById(screenshot.getUser().getId())
                .stream().map(Category::getName).toList();
        return new Prepared(screenshot.getUser().getId(), fileStorage.pathOf(screenshot.getFilePath()), categoryNames);
    }

    private Next acceptText(Long screenshotId, String requestId, String text) {
        Screenshot screenshot = screenshotRepository.findByIdForUpdate(screenshotId).orElse(null);
        if (screenshot == null || !screenshot.isCurrentAnalysis(requestId)) {
            return Next.STOP;
        }
        if (!screenshot.getUser().hasAgreedToAi()) {
            discard(screenshot);
            return Next.STOP;
        }
        screenshot.recordExtractedText(text);
        if (visibleLength(text) < minTextLength) {
            recorder.failure(screenshot, AnalysisFailureReason.NO_TEXT, Instant.now());
            screenshot.failAnalysis(requestId);
            return Next.STOP;
        }
        return Next.CONTINUE;
    }

    private Next save(Long screenshotId, String requestId, AiSuggestion suggestion) {
        Screenshot screenshot = screenshotRepository.findByIdForUpdate(screenshotId).orElse(null);
        if (screenshot == null || !screenshot.isCurrentAnalysis(requestId)) {
            return Next.STOP;
        }
        if (!screenshot.getUser().hasAgreedToAi()) {
            discard(screenshot);
            return Next.STOP;
        }
        // 분석하는 동안 카테고리가 지워졌을 수 있으므로 저장할 때 다시 찾는다.
        Optional<Category> category = suggestion.categoryName() == null ? Optional.empty()
                : categoryRepository.findAllByUserIdOrderById(screenshot.getUser().getId()).stream()
                        .filter(c -> c.getName().equalsIgnoreCase(suggestion.categoryName()))
                        .findFirst();
        recorder.suggestion(screenshot, category.orElse(null), suggestion, Instant.now());
        screenshot.finishAnalysis(requestId);
        return Next.STOP;
    }

    private void fail(Long screenshotId, String requestId, AnalysisFailureReason reason) {
        try {
            inTransaction(() -> {
                Screenshot screenshot = screenshotRepository.findByIdForUpdate(screenshotId).orElse(null);
                if (screenshot != null && screenshot.isCurrentAnalysis(requestId)) {
                    recorder.failure(screenshot, reason, Instant.now());
                    screenshot.failAnalysis(requestId);
                }
                return null;
            });
        } catch (RuntimeException e) {
            log.error("분석 실패를 기록하지 못했습니다. screenshotId={}, 종류={}", screenshotId, e.getClass().getSimpleName());
        }
    }

    private boolean maySend(Long screenshotId, String requestId) {
        return inTransaction(() -> screenshotRepository.findById(screenshotId)
                .map(screenshot -> screenshot.isCurrentAnalysis(requestId) && screenshot.getUser().hasAgreedToAi())
                .orElse(false));
    }

    /** 보내지 않기로 한 요청이 아직 현재 요청이면 미정리로 되돌린다. */
    private Next cancel(Long screenshotId, String requestId) {
        screenshotRepository.findByIdForUpdate(screenshotId)
                .filter(screenshot -> screenshot.isCurrentAnalysis(requestId))
                .ifPresent(this::discard);
        return Next.STOP;
    }

    /** 동의가 없으면 분석하지 않고 미정리로 되돌리며, 읽어 둔 글자도 지운다. */
    private void discard(Screenshot screenshot) {
        screenshot.discardAnalysis();
        screenshot.clearExtractedText();
    }

    private static int visibleLength(String text) {
        return text == null ? 0 : (int) text.codePoints().filter(c -> !Character.isWhitespace(c)).count();
    }

    private static String truncate(String text) {
        return text.codePointCount(0, text.length()) <= MAX_AI_TEXT_LENGTH
                ? text : text.substring(0, text.offsetByCodePoints(0, MAX_AI_TEXT_LENGTH));
    }

    private <T> T inTransaction(Supplier<T> action) {
        return transactionTemplate.execute(status -> action.get());
    }
}
