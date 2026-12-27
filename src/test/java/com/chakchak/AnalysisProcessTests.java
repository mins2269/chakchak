package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.analysis.AiException;
import com.chakchak.analysis.AiRateLimitedException;
import com.chakchak.analysis.AiRequest;
import com.chakchak.analysis.AiTransientException;
import com.chakchak.analysis.OcrException;
import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisProgress;
import com.chakchak.dto.AnalysisStatus;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AnalysisProcessService;
import com.chakchak.service.AnalysisRecoveryScheduler;
import com.chakchak.service.AnalysisRecoveryService;
import com.chakchak.service.AnalysisRequestException;
import com.chakchak.service.AnalysisRequestService;
import com.chakchak.service.AnalysisStatusService;
import com.chakchak.service.CategoryService;
import com.chakchak.service.UserService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/** 분석 처리: OCR → 가리기 → AI → 검증 → 저장. OCR과 AI는 가짜이며 외부 호출이 없다. */
@ExtendWith(OutputCaptureExtension.class)
class AnalysisProcessTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final String SECRET_PHONE = "010-1234-5678";
    private static final String TEXT = """
            카페 할인 쿠폰
            유효기간 2026-12-31 까지
            문의 %s test@example.com
            아메리카노 2잔 4,500원
            """.formatted(SECRET_PHONE);
    private static final String GOOD_RESPONSE = """
            {"category":"쿠폰","title":"카페 할인 쿠폰","tags":["카페","할인"],
             "expiryDate":"2026-12-31","evidence":"유효기간 2026-12-31 까지"}
            """;

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired CategoryService categoryService;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired AnalysisProcessService processService;
    @Autowired AnalysisRecoveryService recoveryService;
    @Autowired AnalysisRecoveryScheduler recoveryScheduler;
    @Autowired AnalysisRequestService analysisRequestService;
    @Autowired AnalysisStatusService analysisStatusService;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 분석에_성공하면_검토_대기가_되고_제안은_스크린샷에_반영하지_않는다(CapturedOutput output) {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenReturn(GOOD_RESPONSE);
        int usedBefore = aiCallBudget.used();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.getAnalysisRequestId()).isNull();
        assertThat(screenshot.getAnalysisRequestedAt()).isNull();
        assertThat(screenshot.getRetryCount()).isZero();
        // 추출 글자는 가리지 않은 원문으로 저장한다.
        assertThat(screenshot.getExtractedText()).contains(SECRET_PHONE, "test@example.com");

        AnalysisResult result = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(result.isReusable()).isTrue();
        assertThat(result.getCategory().getName()).isEqualTo("쿠폰");
        assertThat(result.getTitle()).isEqualTo("카페 할인 쿠폰");
        // AI 태그는 저장하지 않는다.
        assertThat(result.getTags()).isNull();
        assertThat(result.getExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(result.getEvidence()).isEqualTo("유효기간 2026-12-31 까지");

        // '정리 적용' 전에는 스크린샷에 반영하지 않는다.
        assertThat(screenshot.getCategory()).isNull();
        assertThat(screenshot.getTitle()).isNull();
        assertThat(screenshot.getTags()).isEmpty();
        assertThat(screenshot.getExpiryStatus().name()).isEqualTo("UNCONFIRMED");
        assertThat(screenshot.getExpiryDate()).isNull();

        assertThat(aiCallBudget.used()).isEqualTo(usedBefore + 1);
        // 읽은 글자와 응답은 로그에 남기지 않는다.
        assertThat(output.getAll()).doesNotContain(SECRET_PHONE, "test@example.com", "카페 할인 쿠폰");
    }

    @Test
    void AI에는_가린_글자와_카테고리_이름만_보내고_날짜와_금액은_남긴다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenReturn(GOOD_RESPONSE);

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        ArgumentCaptor<AiRequest> captor = ArgumentCaptor.forClass(AiRequest.class);
        verify(aiClassifier).classify(captor.capture());
        AiRequest sent = captor.getValue();
        assertThat(sent.text()).contains("[전화번호]", "[이메일]", "유효기간 2026-12-31 까지", "아메리카노 2잔 4,500원");
        assertThat(sent.text()).doesNotContain(SECRET_PHONE, "test@example.com");
        assertThat(sent.categories()).containsExactly("쿠폰", "일정·신청", "공부", "맛집·장소");
        assertThat(sent.today()).isNotNull();
    }

    @Test
    void 글자가_거의_없으면_AI를_부르지_않고_직접_정리를_안내한다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn("  ab \n ");

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.NO_TEXT);
        verifyNoInteractions(aiClassifier);
        assertThat(screenshot.getExtractedText()).isEqualTo("ab");
        assertThat(analysisStatusService.status(me.getId(), List.of(screenshot.getId())).items().getFirst().message())
                .contains("글자를 찾지 못했어요").contains("직접 정리");
    }

    @Test
    void OCR이_실패하면_OCR_실패로_기록한다() {
        Screenshot failing = analyzing(me);
        Screenshot crashing = analyzing(me);
        when(ocrService.extract(any())).thenThrow(new OcrException("읽지 못했습니다."))
                .thenThrow(new IllegalStateException("예상 밖 오류"));

        processService.process(failing.getId(), failing.getAnalysisRequestId());
        processService.process(crashing.getId(), crashing.getAnalysisRequestId());

        assertFailed(failing, AnalysisFailureReason.OCR_FAILED);
        assertFailed(crashing, AnalysisFailureReason.OCR_FAILED);
        verifyNoInteractions(aiClassifier);
        assertThat(failing.getRetryCount()).isZero();
    }

    @Test
    void AI가_다시_해도_같은_오류면_한_번만_호출하고_실패로_기록한다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiException("400"));
        int usedBefore = aiCallBudget.used();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.AI_FAILED);
        verify(aiClassifier, times(1)).classify(any());
        assertThat(aiCallBudget.used()).isEqualTo(usedBefore + 1);
    }

    @Test
    void 일시_오류는_같은_분석_안에서_다시_호출하고_재시도_횟수에는_세지_않는다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any()))
                .thenThrow(new AiTransientException("503"))
                .thenThrow(new AiTransientException("429"))
                .thenReturn(GOOD_RESPONSE);
        int usedBefore = aiCallBudget.used();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        verify(aiClassifier, times(3)).classify(any());
        // 재호출도 하루 한도에 센다.
        assertThat(aiCallBudget.used()).isEqualTo(usedBefore + 3);
        assertThat(screenshot.getRetryCount()).isZero();
    }

    @Test
    void 일시_오류가_계속되면_실패로_기록하고_호출은_모두_센다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiTransientException("503"));
        int usedBefore = aiCallBudget.used();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.AI_FAILED);
        verify(aiClassifier, times(3)).classify(any());
        assertThat(aiCallBudget.used()).isEqualTo(usedBefore + 3);
        assertThat(screenshot.getRetryCount()).isZero();
        assertThat(screenshot.canRequestAnalysis(analysisResultRepository.findById(screenshot.getId()).orElseThrow()))
                .isTrue();
    }

    @Test
    void 하루_호출_한도를_다_쓰면_AI를_부르지_않고_실패로_기록한다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        doReturn(false).when(aiCallBudget).tryAcquire();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.DAILY_LIMIT);
        verifyNoInteractions(aiClassifier);
        assertThat(analysisStatusService.status(me.getId(), List.of(screenshot.getId())).items().getFirst().message())
                .contains("오늘 AI 분석 한도").contains("직접 정리");
    }

    @Test
    void 요청이_많다는_응답이_계속되면_잠시_후_다시_시도와_직접_정리를_안내한다() throws Exception {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiRateLimitedException("429"));
        int usedBefore = aiCallBudget.used();

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.RATE_LIMITED);
        // 같은 분석 안에서 정해진 횟수까지 다시 호출하고, 모두 하루 한도에 센다.
        verify(aiClassifier, times(3)).classify(any());
        assertThat(aiCallBudget.used()).isEqualTo(usedBefore + 3);
        assertThat(screenshot.getRetryCount()).isZero();
        assertThat(analysisStatusService.status(me.getId(), List.of(screenshot.getId())).items().getFirst().message())
                .contains("잠시 후 다시 시도").contains("직접 정리");
        // 나중에 다시 보낼 수 있고, 직접 정리 경로가 화면에 있다.
        assertThat(screenshot.canRequestAnalysis(analysisResultRepository.findById(screenshot.getId()).orElseThrow()))
                .isTrue();
        mockMvc.perform(get("/ai/status").param("item", screenshot.getId().toString()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("잠시 후 다시 시도")))
                .andExpect(content().string(containsString("href=\"/organize?pick=" + screenshot.getId() + "\"")));
    }

    @Test
    void 다른_일시_오류가_계속되면_요청이_많다는_안내가_아니라_일반_실패다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiTransientException("503"));

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.AI_FAILED);
        assertThat(analysisStatusService.status(me.getId(), List.of(screenshot.getId())).items().getFirst().message())
                .doesNotContain("잠시 후");
    }

    @Test
    void 오늘_남은_호출이_새로_분석할_장수보다_적으면_요청을_받지_않는다() {
        Screenshot first = screenshot(me);
        Screenshot second = screenshot(me);
        Screenshot reusable = screenshot(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(reusable, null, "제목", null, null, BASE));
        doReturn(1).when(aiCallBudget).remaining();

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(),
                List.of(first.getId(), second.getId()), true))
                .isInstanceOf(AnalysisRequestException.class)
                .hasMessageContaining("호출 한도");
        assertThat(first.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(second.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);

        // 기존 제안은 AI를 부르지 않으므로 한도에 세지 않는다.
        analysisRequestService.request(me.getId(), List.of(first.getId(), reusable.getId()), false);
        assertThat(first.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(reusable.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 요청은_커밋된_뒤에만_처리를_시작한다() {
        Screenshot screenshot = screenshot(me);

        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), true);

        // 시험은 커밋하지 않고 끝나므로 처리를 시작하지 않는다. 커밋하는 경우는 동시 실행 시험에서 확인한다.
        verifyNoInteractions(analysisDispatcher);
    }

    @Test
    void 알_수_없는_카테고리와_깨진_응답을_처리한다() {
        Screenshot unknown = analyzing(me);
        Screenshot broken = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenReturn("{\"category\":\"여행\",\"title\":\"제목\"}")
                .thenReturn("이 응답은 JSON이 아닙니다 010-1234-5678");

        processService.process(unknown.getId(), unknown.getAnalysisRequestId());
        processService.process(broken.getId(), broken.getAnalysisRequestId());

        AnalysisResult result = analysisResultRepository.findById(unknown.getId()).orElseThrow();
        assertThat(unknown.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(result.getCategory()).isNull();
        assertThat(result.getTitle()).isEqualTo("제목");
        assertFailed(broken, AnalysisFailureReason.INVALID_RESPONSE);
    }

    @Test
    void 근거가_글자에_없는_날짜는_저장하지_않는다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenReturn("""
                {"category":"쿠폰","expiryDate":"2026-12-25","evidence":"12월 25일까지 사용하세요"}
                """);

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        AnalysisResult result = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(result.getExpiryDate()).isNull();
        assertThat(result.getEvidence()).isNull();
        assertThat(result.getCategory().getName()).isEqualTo("쿠폰");
    }

    @Test
    void 예상_밖_오류가_나도_분석_중으로_남지_않고_로그에_글자를_남기지_않는다(CapturedOutput output) {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new IllegalStateException("민감한 글자 " + SECRET_PHONE));

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertFailed(screenshot, AnalysisFailureReason.AI_FAILED);
        assertThat(output.getAll()).contains("분석 처리 중 오류가 났습니다").contains("IllegalStateException");
        assertThat(output.getAll()).doesNotContain(SECRET_PHONE, "민감한 글자");
    }

    @Test
    void 재시도에_성공하면_이전_실패_기록을_새_제안으로_바꾼다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiException("400")).thenReturn(GOOD_RESPONSE);
        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());
        assertFailed(screenshot, AnalysisFailureReason.AI_FAILED);

        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false);
        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
        assertThat(analysisResultRepository.findAll()).hasSize(1);
        AnalysisResult result = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(result.isFailure()).isFalse();
        assertThat(result.getTitle()).isEqualTo("카페 할인 쿠폰");
    }

    @Test
    void 분석하는_동안_카테고리가_지워지면_해당_없음으로_저장한다() {
        Screenshot screenshot = analyzing(me);
        Category coupon = categoryRepository.findAllByUserIdOrderById(me.getId()).getFirst();
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenAnswer(invocation -> {
            categoryService.delete(me.getId(), coupon.getId());
            return GOOD_RESPONSE;
        });

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(analysisResultRepository.findById(screenshot.getId()).orElseThrow().getCategory()).isNull();
    }

    @Test
    void 처음부터_동의가_없으면_글자를_읽지_않고_미정리로_되돌린다() {
        Screenshot screenshot = analyzing(me);
        revokeConsent(me);

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertDiscarded(screenshot);
        verifyNoInteractions(ocrService, aiClassifier);
    }

    @Test
    void 글자를_읽는_사이_동의를_철회하면_AI로_보내지_않고_글자를_지운다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenAnswer(invocation -> {
            revokeConsent(me);
            return TEXT;
        });

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertDiscarded(screenshot);
        verifyNoInteractions(aiClassifier);
    }

    @Test
    void AI_응답을_기다리는_사이_동의를_철회하면_제안을_저장하지_않는다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenAnswer(invocation -> {
            revokeConsent(me);
            return GOOD_RESPONSE;
        });

        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());

        assertDiscarded(screenshot);
        verify(aiClassifier).classify(any());
    }

    @Test
    void 늦게_도착한_응답은_새_요청을_건드리지_않고_버린다() {
        Screenshot screenshot = analyzing(me);
        String oldRequestId = screenshot.getAnalysisRequestId();
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenAnswer(invocation -> {
            // 응답을 기다리는 사이 분석이 되돌려지고 새 요청이 시작되었다.
            screenshot.discardAnalysis();
            screenshot.startAnalysis(null, "new-request", Instant.now());
            return GOOD_RESPONSE;
        });

        processService.process(screenshot.getId(), oldRequestId);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(screenshot.getAnalysisRequestId()).isEqualTo("new-request");
        assertThat(analysisResultRepository.findById(screenshot.getId())).isEmpty();
    }

    @Test
    void 이미_끝난_요청과_없는_스크린샷은_처리하지_않는다() {
        Screenshot screenshot = analyzing(me);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenReturn(GOOD_RESPONSE);
        String requestId = screenshot.getAnalysisRequestId();
        processService.process(screenshot.getId(), requestId);

        processService.process(screenshot.getId(), requestId);
        processService.process(screenshot.getId(), "other-request");
        processService.process(-1L, requestId);

        verify(ocrService, times(1)).extract(any());
        verify(aiClassifier, times(1)).classify(any());
        assertThat(analysisResultRepository.findAll()).hasSize(1);
    }

    @Test
    void 멈춘_분석만_시간_초과로_실패_처리하고_늦은_응답은_버린다() {
        Screenshot stalled = analyzing(me);
        ReflectionTestUtils.setField(stalled, "analysisRequestedAt", Instant.now().minus(Duration.ofMinutes(20)));
        String stalledRequestId = stalled.getAnalysisRequestId();
        Screenshot fresh = analyzing(me);
        Screenshot reviewing = screenshot(me);

        int recovered = recoveryService.recoverStalled(Instant.now(), Duration.ofMinutes(15));

        assertThat(recovered).isEqualTo(1);
        assertFailed(stalled, AnalysisFailureReason.TIMEOUT);
        assertThat(stalled.getRetryCount()).isZero();
        assertThat(fresh.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(reviewing.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);

        // 뒤늦게 시작된 처리는 아무것도 하지 않는다.
        processService.process(stalled.getId(), stalledRequestId);
        verify(ocrService, never()).extract(any());
        assertFailed(stalled, AnalysisFailureReason.TIMEOUT);
        // 시간 초과도 재시도할 수 있다.
        assertThat(stalled.canRequestAnalysis(analysisResultRepository.findById(stalled.getId()).orElseThrow()))
                .isTrue();
    }

    @Test
    void 서버를_다시_시작하면_남은_분석_중을_모두_실패_처리한다() {
        Screenshot first = analyzing(me);
        Screenshot second = analyzing(other);
        Screenshot organized = screenshot(me);

        recoveryScheduler.onStartup();

        assertFailed(first, AnalysisFailureReason.TIMEOUT);
        assertFailed(second, AnalysisFailureReason.TIMEOUT);
        assertThat(organized.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    @Test
    void 분석_상태는_본인의_항목만_순서대로_보여준다() throws Exception {
        Screenshot analyzing = analyzing(me);
        Screenshot reviewing = screenshot(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(reviewing, null, "제목", null, null, BASE));
        reviewing.reviewExisting(analysisResultRepository.findById(reviewing.getId()).orElseThrow());
        Screenshot failed = analyzing(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.failed(failed, AnalysisFailureReason.AI_FAILED, BASE));
        failed.failAnalysis(failed.getAnalysisRequestId());
        Screenshot theirs = analyzing(other);

        AnalysisStatus status = analysisStatusService.status(me.getId(),
                List.of(failed.getId(), theirs.getId(), analyzing.getId(), reviewing.getId(), -1L));

        assertThat(status.items()).extracting(item -> item.id())
                .containsExactly(failed.getId(), analyzing.getId(), reviewing.getId());
        assertThat(status.items()).extracting(item -> item.progress()).containsExactly(
                AnalysisProgress.FAILED, AnalysisProgress.ANALYZING, AnalysisProgress.REVIEW_READY);
        assertThat(status.analyzing()).isEqualTo(1);
        assertThat(status.reviewReady()).isEqualTo(1);
        assertThat(status.failed()).isEqualTo(1);

        mockMvc.perform(get("/ai/status.json").param("item", analyzing.getId().toString())
                        .param("item", theirs.getId().toString()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].progress").value("ANALYZING"))
                .andExpect(jsonPath("$.analyzing").value(1));
        // 화면의 링크는 쉼표로 이은 형태로도 만들어진다.
        mockMvc.perform(get("/ai/status.json")
                        .param("item", analyzing.getId() + "," + reviewing.getId() + "," + theirs.getId())
                        .with(user(me)))
                .andExpect(jsonPath("$.items.length()").value(2));
        mockMvc.perform(get("/ai/status").param("item", analyzing.getId().toString()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<b>1장</b>을 읽고 있어요")));
        mockMvc.perform(get("/ai/status.json")).andExpect(status().is3xxRedirection());
    }

    private void assertFailed(Screenshot screenshot, AnalysisFailureReason reason) {
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
        assertThat(screenshot.getAnalysisRequestId()).isNull();
        assertThat(analysisResultRepository.findById(screenshot.getId()).orElseThrow().getFailureReason())
                .isEqualTo(reason);
    }

    /** 동의가 없어 분석하지 않고 미정리로 돌아간다. 읽은 글자와 제안은 남지 않는다. */
    private void assertDiscarded(Screenshot screenshot) {
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.getAnalysisRequestId()).isNull();
        assertThat(screenshot.getExtractedText()).isNull();
        assertThat(analysisResultRepository.findById(screenshot.getId())).isEmpty();
    }

    private void revokeConsent(LoginUser loginUser) {
        ReflectionTestUtils.setField(userRepository.findById(loginUser.getId()).orElseThrow(), "aiAgreedAt", null);
    }

    /** 동의했고 분석을 막 요청한 항목 */
    private Screenshot analyzing(LoginUser owner) {
        userRepository.findById(owner.getId()).orElseThrow().agreeToAi(BASE);
        Screenshot screenshot = screenshot(owner);
        screenshot.startAnalysis(null, "request-" + sequence, Instant.now());
        return screenshotRepository.saveAndFlush(screenshot);
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "process-" + number + ".png", "image/png",
                "process-" + number, null, BASE.plusSeconds(number)));
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
