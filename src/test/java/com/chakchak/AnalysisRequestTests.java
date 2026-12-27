package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisItem;
import com.chakchak.dto.AnalysisItemState;
import com.chakchak.dto.AnalysisRequestResult;
import com.chakchak.dto.AnalysisSelect;
import com.chakchak.dto.AnalysisTask;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiConsentRequiredException;
import com.chakchak.service.AnalysisRequestException;
import com.chakchak.service.AnalysisRequestService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AI 모드의 대상 선택과 분석 요청. AI와 OCR은 호출하지 않는다. */
class AnalysisRequestTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired AnalysisRequestService analysisRequestService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired EntityManager entityManager;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 선택_화면은_항목의_상태를_구분하고_분석_중과_정리_완료는_뺀다() {
        Screenshot fresh = screenshot(me);
        Screenshot retryable = failed(screenshot(me), AnalysisFailureReason.AI_FAILED, 0);
        Screenshot exhausted = failed(screenshot(me), AnalysisFailureReason.AI_FAILED, 1);
        Screenshot noText = failed(screenshot(me), AnalysisFailureReason.NO_TEXT, 0);
        Screenshot suggested = withSuggestion(screenshot(me));
        Screenshot reviewing = withSuggestion(screenshot(me));
        reviewing.reviewExisting(analysisResultRepository.findById(reviewing.getId()).orElseThrow());
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req-1", BASE);
        Screenshot organized = screenshot(me);
        organized.organize(category(me));
        Screenshot later = screenshot(me);
        later.moveToLater();
        screenshot(other);

        AnalysisSelect select = analysisRequestService.open(me.getId(), false);

        assertThat(select.items()).extracting(AnalysisItem::id).containsExactly(
                fresh.getId(), retryable.getId(), exhausted.getId(), noText.getId(),
                suggested.getId(), reviewing.getId(), later.getId());
        assertThat(select.items()).extracting(AnalysisItem::state).containsExactly(
                AnalysisItemState.NEW, AnalysisItemState.RETRYABLE, AnalysisItemState.FAILED_FINAL,
                AnalysisItemState.FAILED_FINAL, AnalysisItemState.HAS_SUGGESTION, AnalysisItemState.HAS_SUGGESTION,
                AnalysisItemState.NEW);
        assertThat(select.items()).extracting(AnalysisItem::selectable)
                .containsExactly(true, true, false, false, true, true, true);
        assertThat(select.analyzingCount()).isEqualTo(1);
        assertThat(select.maxItems()).isEqualTo(20);
        assertThat(select.agreed()).isFalse();

        assertThat(analysisRequestService.open(me.getId(), true).items())
                .extracting(AnalysisItem::id).containsExactly(later.getId());
    }

    @Test
    void 선택_화면을_보여준다() throws Exception {
        screenshot(me);
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req-1", BASE);

        mockMvc.perform(get("/ai").with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("한 번에 <b>20장</b>")))
                .andExpect(content().string(containsString("분석 중인 사진 <b>1장</b>은 선택할 수 없어요")))
                .andExpect(content().string(containsString("선택한 사진 AI 분석")));
        mockMvc.perform(get("/ai").param("later", "true").with(user(me)))
                .andExpect(content().string(containsString("AI로 분석할 <b>사진</b>이 없어요")));
    }

    @Test
    void 취소하면_미정리로_되돌리고_늦게_온_요청은_버린다() throws Exception {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);
        Screenshot screenshot = screenshot(me);
        Screenshot theirs = screenshot(other);
        theirs.startAnalysis(null, "theirs", BASE);
        var task = analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false).tasks().getFirst();

        mockMvc.perform(post("/ai/cancel").param("item", screenshot.getId().toString(), theirs.getId().toString())
                        .with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai"))
                .andExpect(flash().attribute("message", "분석을 취소했어요."));

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.isCurrentAnalysis(task.requestId())).isFalse();
        // 남의 분석은 취소할 수 없다.
        assertThat(theirs.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 로그인하지_않으면_AI_모드를_쓸_수_없다() throws Exception {
        mockMvc.perform(get("/ai")).andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/ai/request").with(csrf())).andExpect(status().is3xxRedirection());
    }

    @Test
    void 동의하지_않았으면_동의를_받고_아무것도_바꾸지_않는다() {
        Screenshot screenshot = screenshot(me);

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false))
                .isInstanceOf(AiConsentRequiredException.class);

        assertThat(userRepository.findById(me.getId()).orElseThrow().hasAgreedToAi()).isFalse();
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.getAnalysisRequestId()).isNull();
    }

    @Test
    void 동의하면_기록하고_분석을_요청한다() {
        Screenshot first = screenshot(me);
        Screenshot second = screenshot(me);

        AnalysisRequestResult result = analysisRequestService.request(me.getId(),
                List.of(second.getId(), first.getId()), true);

        assertThat(userRepository.findById(me.getId()).orElseThrow().hasAgreedToAi()).isTrue();
        // 오래된 것부터 처리한다.
        assertThat(result.tasks()).extracting(AnalysisTask::screenshotId).containsExactly(first.getId(), second.getId());
        assertThat(result.reviewReady()).isZero();
        assertThat(result.tasks()).extracting(AnalysisTask::requestId).doesNotHaveDuplicates();
        for (Screenshot screenshot : List.of(first, second)) {
            assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
            assertThat(screenshot.getAnalysisRequestId()).isNotBlank();
            assertThat(screenshot.getAnalysisRequestedAt()).isNotNull();
        }
        assertThat(result.tasks().getFirst().requestId()).isEqualTo(first.getAnalysisRequestId());
    }

    @Test
    void 이미_동의했으면_다시_묻지_않는다() {
        agree(me);
        Screenshot screenshot = screenshot(me);

        AnalysisRequestResult result = analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false);

        assertThat(result.tasks()).hasSize(1);
        assertThat(analysisRequestService.open(me.getId(), false).agreed()).isTrue();
    }

    @Test
    void 나중에_항목을_보내면_나중에를_해제한다() {
        agree(me);
        Screenshot screenshot = screenshot(me);
        screenshot.moveToLater();

        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false);

        assertThat(screenshot.isLater()).isFalse();
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 기존_제안이_있으면_AI를_호출하지_않고_검토_대기로_올린다() {
        agree(me);
        Screenshot suggested = withSuggestion(screenshot(me));
        suggested.moveToLater();
        Screenshot reviewing = withSuggestion(screenshot(me));
        reviewing.reviewExisting(analysisResultRepository.findById(reviewing.getId()).orElseThrow());
        Screenshot fresh = screenshot(me);

        AnalysisRequestResult result = analysisRequestService.request(me.getId(),
                List.of(suggested.getId(), reviewing.getId(), fresh.getId()), false);

        assertThat(result.tasks()).extracting(AnalysisTask::screenshotId).containsExactly(fresh.getId());
        assertThat(result.reviewReady()).isEqualTo(2);
        assertThat(suggested.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(suggested.isLater()).isFalse();
        assertThat(suggested.getAnalysisRequestId()).isNull();
        assertThat(reviewing.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(fresh.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 한_번에_20장까지만_보내고_기존_제안도_장수에_포함한다() {
        agree(me);
        List<Long> twenty = new ArrayList<>();
        for (int i = 0; i < 19; i++) {
            twenty.add(screenshot(me).getId());
        }
        twenty.add(withSuggestion(screenshot(me)).getId());
        Screenshot extra = screenshot(me);
        List<Long> twentyOne = new ArrayList<>(twenty);
        twentyOne.add(extra.getId());

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), twentyOne, false))
                .isInstanceOf(AnalysisRequestException.class)
                .hasMessageContaining("최대 20장");
        assertThat(extra.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(analysisRequestService.open(me.getId(), false).analyzingCount()).isZero();

        AnalysisRequestResult result = analysisRequestService.request(me.getId(), twenty, false);

        assertThat(result.tasks()).hasSize(19);
        assertThat(result.reviewReady()).isEqualTo(1);
    }

    @Test
    void 선택이_없거나_같은_항목을_여러_번_고르면_거절한다() {
        agree(me);
        Screenshot screenshot = screenshot(me);

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(), false))
                .isInstanceOf(AnalysisRequestException.class);
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), null, false))
                .isInstanceOf(AnalysisRequestException.class);
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(),
                List.of(screenshot.getId(), screenshot.getId()), false))
                .isInstanceOf(AnalysisRequestException.class);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    @Test
    void 다른_사용자의_항목이_하나라도_있으면_내_항목도_바꾸지_않는다() {
        agree(me);
        Screenshot mine = screenshot(me);
        Screenshot theirs = screenshot(other);

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(),
                List.of(mine.getId(), theirs.getId()), false))
                .isInstanceOf(AnalysisRequestException.class)
                .hasMessageContaining("상태가 바뀌었어요");
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(-1L), false))
                .isInstanceOf(AnalysisRequestException.class);

        assertThat(mine.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(theirs.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(theirs.getAnalysisRequestId()).isNull();
    }

    @Test
    void 이미_분석_중이거나_정리를_마친_항목이_있으면_중복_요청으로_거절한다() {
        agree(me);
        Screenshot fresh = screenshot(me);
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req-1", BASE);
        Screenshot organized = screenshot(me);
        organized.organize(category(me));

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(),
                List.of(fresh.getId(), analyzing.getId()), false)).isInstanceOf(AnalysisRequestException.class);
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(),
                List.of(fresh.getId(), organized.getId()), false)).isInstanceOf(AnalysisRequestException.class);

        assertThat(fresh.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(analyzing.getAnalysisRequestId()).isEqualTo("req-1");
        assertThat(organized.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);

        // 같은 요청을 한 번 더 보내도 이미 시작한 분석을 건드리지 않는다.
        analysisRequestService.request(me.getId(), List.of(fresh.getId()), false);
        String requestId = fresh.getAnalysisRequestId();
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(fresh.getId()), false))
                .isInstanceOf(AnalysisRequestException.class);
        assertThat(fresh.getAnalysisRequestId()).isEqualTo(requestId);
    }

    @Test
    void 실패한_항목은_한_번만_다시_분석할_수_있다() {
        agree(me);
        Screenshot screenshot = failed(screenshot(me), AnalysisFailureReason.AI_FAILED, 0);

        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);

        // 또 실패하면 직접 정리를 안내한다.
        screenshot.failAnalysis(screenshot.getAnalysisRequestId());
        analysisResultRepository.findById(screenshot.getId()).orElseThrow()
                .fail(AnalysisFailureReason.AI_FAILED, BASE);

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false))
                .isInstanceOf(AnalysisRequestException.class);
        assertThat(analysisRequestService.open(me.getId(), false).items().getFirst().state())
                .isEqualTo(AnalysisItemState.FAILED_FINAL);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
    }

    @Test
    void 글자가_없어_실패한_항목은_보낼_수_없다() {
        agree(me);
        Screenshot screenshot = failed(screenshot(me), AnalysisFailureReason.NO_TEXT, 0);

        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false))
                .isInstanceOf(AnalysisRequestException.class);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
        assertThat(screenshot.getRetryCount()).isZero();
    }

    @Test
    void 동의_화면은_선택한_항목을_이어받고_동의하면_요청한다() throws Exception {
        Screenshot first = screenshot(me);
        Screenshot second = screenshot(me);

        // CSRF 없이는 거절
        mockMvc.perform(post("/ai/request").param("item", first.getId().toString()).with(user(me)))
                .andExpect(status().isForbidden());

        mockMvc.perform(request(me, false, first, second))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<b>Google 제품 개선</b>에 쓰일 수 있어요")))
                .andExpect(content().string(containsString("동의하고 분석")))
                .andExpect(content().string(containsString("동의하지 않고 직접 정리하기")))
                .andExpect(content().string(containsString("value=\"" + first.getId() + "\"")))
                .andExpect(content().string(containsString("value=\"" + second.getId() + "\"")));
        assertThat(first.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);

        mockMvc.perform(request(me, true, first, second))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/ai/status?item=" + first.getId() + "&item=" + second.getId()))
                .andExpect(flash().attributeExists("message"));
        assertThat(first.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(second.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 요청이_거절되면_선택_화면으로_돌아가_이유를_알린다() throws Exception {
        agree(me);
        Screenshot theirs = screenshot(other);

        mockMvc.perform(request(me, false, theirs))
                .andExpect(redirectedUrl("/ai?later=false"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(request(me, false))
                .andExpect(redirectedUrl("/ai?later=false"))
                .andExpect(flash().attribute("error", "분석할 스크린샷을 선택해 주세요."));
        mockMvc.perform(post("/ai/request").param("item", "abc").with(user(me)).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/ai").with(user(me)))
                .andExpect(content().string(not(containsString("분석 중인 스크린샷"))));
    }

    @Test
    void 홈과_미정리_화면에서_AI로_갈_수_있다() throws Exception {
        screenshot(me).moveToLater();
        // '나중에' 항목도 미정리이므로 홈의 퍼키가 선택 창을 연다.
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("data-sheet-open=\"ask\"")));
        screenshot(me);

        // 선택 창의 두 링크는 AI 선택 화면과 직접 정리의 사진 고르기로 간다.
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("href=\"/ai\"")))
                .andExpect(content().string(containsString("href=\"/pick\"")));
        mockMvc.perform(get("/archive/unsorted").with(user(me)))
                .andExpect(content().string(containsString("퍼키에게 맡기기")))
                .andExpect(content().string(containsString("action=\"/ai/request\"")));
    }

    private MockHttpServletRequestBuilder request(LoginUser loginUser, boolean agree, Screenshot... screenshots) {
        MockHttpServletRequestBuilder builder = post("/ai/request").param("later", "false")
                .with(user(loginUser)).with(csrf());
        for (Screenshot screenshot : screenshots) {
            builder.param("item", screenshot.getId().toString());
        }
        if (agree) {
            builder.param("agree", "true");
        }
        return builder;
    }

    private void agree(LoginUser loginUser) {
        userRepository.findById(loginUser.getId()).orElseThrow().agreeToAi(BASE);
    }

    /** 분석에 실패한 항목. 재시도 횟수를 맞춘다. */
    private Screenshot failed(Screenshot screenshot, AnalysisFailureReason reason, int retries) {
        AnalysisResult previous = null;
        for (int i = 0; i <= retries; i++) {
            screenshot.startAnalysis(previous, "req-" + i, BASE);
            screenshot.failAnalysis("req-" + i);
            previous = previous == null
                    ? analysisResultRepository.saveAndFlush(AnalysisResult.failed(screenshot, reason, BASE))
                    : previous;
            previous.fail(reason, BASE);
        }
        return screenshot;
    }

    private Screenshot withSuggestion(Screenshot screenshot) {
        analysisResultRepository.saveAndFlush(
                AnalysisResult.suggested(screenshot, category(me), "제목", null, null, BASE));
        return screenshot;
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "request-" + number + ".png", "image/png",
                "request-" + number, null, BASE.plusSeconds(number)));
    }

    private Category category(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
