package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Draft;
import com.chakchak.analysis.AiTransientException;
import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiConsentService;
import com.chakchak.service.AnalysisProcessService;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** 설정의 AI 분석 동의 변경과 철회 */
class AiConsentTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final LocalDate EXPIRY = LocalDate.of(2099, 12, 31);
    private static final String TEXT = "카페 할인 쿠폰 유효기간 2099-12-31 까지";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired AiConsentService consentService;
    @Autowired AnalysisProcessService processService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository resultRepository;
    @Autowired DraftRepository draftRepository;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
        consentService.agree(me.getId());
        consentService.agree(other.getId());
    }

    @Test
    void 철회하면_검토_대기와_분석_중은_미정리가_되고_글자와_적용_전_제안을_지운다() {
        Screenshot pending = read(screenshot(me));
        suggest(pending);
        pending.reviewExisting(result(pending));
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req", BASE);
        analyzing.recordExtractedText(TEXT);
        Screenshot later = read(screenshot(me));
        suggest(later);
        later.moveToLater();
        Draft draft = Draft.of(pending);
        draft.edit(category(me), "제목", "메모", DraftAction.ORGANIZE, ExpirySelection.NOT_CHOSEN, BASE);
        draftRepository.saveAndFlush(draft);

        consentService.withdraw(me.getId());

        assertThat(consentService.hasAgreed(me.getId())).isFalse();
        assertThat(pending.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(analyzing.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(analyzing.getAnalysisRequestId()).isNull();
        assertThat(later.isLater()).isTrue();
        assertThat(java.util.List.of(pending, analyzing, later)).allSatisfy(s -> assertThat(s.getExtractedText()).isNull());
        assertThat(resultRepository.findById(pending.getId())).isEmpty();
        assertThat(resultRepository.findById(later.getId())).isEmpty();
        assertThat(draftRepository.findById(pending.getId())).hasValueSatisfying(
                saved -> assertThat(saved.getMemo()).isEqualTo("메모"));
    }

    @Test
    void 적용한_정보와_실패_기록은_유지하고_근거_문장만_지운다() {
        Screenshot applied = read(screenshot(me));
        suggest(applied);
        applied.organize(category(me));
        applied.rename("교환권");
        applied.confirmExpiry(EXPIRY);
        result(applied).markApplied(BASE);
        Screenshot failed = read(screenshot(me));
        failed.startAnalysis(null, "first", BASE);
        resultRepository.saveAndFlush(AnalysisResult.failed(failed, AnalysisFailureReason.AI_FAILED, BASE));
        failed.failAnalysis("first");
        failed.startAnalysis(result(failed), "retry", BASE);
        failed.failAnalysis("retry");
        Screenshot theirs = read(screenshot(other));
        suggest(theirs);

        consentService.withdraw(me.getId());

        assertThat(applied.getTitle()).isEqualTo("교환권");
        assertThat(applied.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(applied.getExpiryStatus()).isEqualTo(ExpiryStatus.CONFIRMED);
        assertThat(result(applied).getExpiryDate()).isEqualTo(EXPIRY);
        assertThat(result(applied).getEvidence()).isNull();
        assertThat(failed.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(result(failed).isFailure()).isTrue();
        assertThat(failed.getExtractedText()).isNull();
        assertThat(consentService.hasAgreed(other.getId())).isTrue();
        assertThat(theirs.getExtractedText()).isNotNull();
        assertThat(result(theirs).getEvidence()).isNotNull();
    }

    @Test
    void 철회한_뒤에_처리되는_요청은_보내지도_저장하지도_않는다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req", BASE);
        consentService.withdraw(me.getId());
        consentService.agree(me.getId());

        processService.process(screenshot.getId(), "req");

        verify(aiClassifier, never()).classify(any());
        assertThat(resultRepository.findById(screenshot.getId())).isEmpty();
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    @Test
    void 일시_오류_뒤에_다시_보내기_전에도_동의를_확인한다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req", BASE);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenAnswer(invocation -> {
            consentService.withdraw(me.getId());
            throw new AiTransientException("503");
        });

        processService.process(screenshot.getId(), "req");

        verify(aiClassifier, times(1)).classify(any());
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.getExtractedText()).isNull();
        assertThat(resultRepository.findById(screenshot.getId())).isEmpty();
    }

    @Test
    void 설정에서_동의_상태를_보고_바꾼다() throws Exception {
        mockMvc.perform(get("/settings").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("role=\"switch\" aria-checked=\"true\"")))
                .andExpect(content().string(containsString("href=\"/settings/home-screen\"")));
        mockMvc.perform(get("/settings/ai").with(user(me)))
                .andExpect(content().string(containsString("<b>Google 제품 개선</b>에 쓰일 수 있어요")))
                .andExpect(content().string(containsString("동의 철회")));

        mockMvc.perform(post("/settings/ai").with(user(me)).with(csrf()).param("agree", "false"))
                .andExpect(redirectedUrl("/settings"));
        assertThat(consentService.hasAgreed(me.getId())).isFalse();
        mockMvc.perform(get("/settings/ai").with(user(me)))
                .andExpect(content().string(containsString("<b>Google 제품 개선</b>에 쓰일 수 있어요")))
                .andExpect(content().string(containsString("AI 분석에 동의")));

        mockMvc.perform(post("/settings/ai").with(user(me)).with(csrf()).param("agree", "true"))
                .andExpect(redirectedUrl("/settings"));
        assertThat(consentService.hasAgreed(me.getId())).isTrue();
        mockMvc.perform(post("/settings/ai").with(user(me)).param("agree", "false"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/settings/home-screen").with(user(me)))
                .andExpect(content().string(containsString("<b>홈 화면에 추가</b>해야 만료 알림")));
    }

    private Screenshot read(Screenshot screenshot) {
        screenshot.recordExtractedText(TEXT);
        return screenshot;
    }

    private void suggest(Screenshot screenshot) {
        resultRepository.saveAndFlush(AnalysisResult.suggested(screenshot, null, "교환권", EXPIRY,
                "유효기간 2099-12-31 까지", BASE));
    }

    private AnalysisResult result(Screenshot screenshot) {
        return resultRepository.findById(screenshot.getId()).orElseThrow();
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User found = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(found, "consent-" + number + ".png", "image/png",
                "consent-" + number, null, BASE.plusSeconds(number)));
    }

    private Category category(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
