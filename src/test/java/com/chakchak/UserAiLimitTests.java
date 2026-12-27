package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;

import com.chakchak.analysis.AiException;
import com.chakchak.analysis.AiTransientException;
import com.chakchak.analysis.OcrException;
import com.chakchak.analysis.UserAiQuota;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisItem;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AnalysisProcessService;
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

/** 1인당 하루 AI 분석 한도(20장) */
class UserAiLimitTests extends IntegrationTest {

    private static final String MESSAGE = AnalysisRequestService.USER_LIMIT_MESSAGE;
    private static final String TEXT = "카페 할인 쿠폰 유효기간 2026-12-31 까지";
    private static final String RESPONSE = "{\"category\":\"쿠폰\",\"title\":\"쿠폰\"}";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired AnalysisRequestService analysisRequestService;
    @Autowired AnalysisProcessService processService;
    @Autowired UserAiQuota userAiQuota;
    @Autowired EntityManager entityManager;

    LoginUser me;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("limit@example.com");
    }

    @Test
    void 보내기를_기다리는_사진까지_합쳐_20장을_넘기지_않는다() {
        analysisRequestService.request(me.getId(), ids(screenshots(18)), true);
        assertThat(remaining()).isEqualTo(2);

        List<Screenshot> three = screenshots(3);
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), ids(three), false))
                .isInstanceOf(AnalysisRequestException.class).hasMessage(MESSAGE);
        assertThat(three).allMatch(s -> s.getStatus() == ScreenshotStatus.UNORGANIZED);

        analysisRequestService.request(me.getId(), ids(three.subList(0, 2)), false);
        assertThat(remaining()).isZero();
    }

    @Test
    void 보낸_사진만_세고_실패해도_센다() {
        List<Screenshot> list = screenshots(4);
        analysisRequestService.request(me.getId(), ids(list), true);
        assertThat(remaining()).isEqualTo(16);

        // 글자가 거의 없음, OCR 실패: 보내지 않았으므로 돌려받는다.
        when(ocrService.extract(any())).thenReturn("글").thenThrow(new OcrException("실패")).thenReturn(TEXT);
        process(list.get(0));
        process(list.get(1));
        assertThat(userAiQuota.sentToday(me.getId())).isEmpty();
        assertThat(remaining()).isEqualTo(18);

        // 성공과 실패(내부 재호출 포함)는 사진마다 한 장
        when(aiClassifier.classify(any())).thenReturn(RESPONSE).thenThrow(new AiTransientException("503"));
        process(list.get(2));
        process(list.get(3));
        assertThat(userAiQuota.sentToday(me.getId()))
                .containsExactlyInAnyOrder(list.get(2).getId(), list.get(3).getId());
        assertThat(remaining()).isEqualTo(18);
    }

    @Test
    void 서비스_전체_한도로_보내지_못하면_세지_않는다() {
        Screenshot screenshot = screenshots(1).getFirst();
        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), true);
        when(ocrService.extract(any())).thenReturn(TEXT);
        doReturn(false).when(aiCallBudget).tryAcquire();

        process(screenshot);

        verifyNoInteractions(aiClassifier);
        assertThat(remaining()).isEqualTo(20);
    }

    @Test
    void 남은_장수가_없어도_같은_사진의_재분석과_기존_제안은_받는다() {
        List<Screenshot> list = screenshots(1);
        Screenshot failed = list.getFirst();
        analysisRequestService.request(me.getId(), ids(list), true);
        when(ocrService.extract(any())).thenReturn(TEXT);
        when(aiClassifier.classify(any())).thenThrow(new AiException("400"));
        process(failed);
        for (long id = 1; id <= 19; id++) {
            userAiQuota.recordSent(me.getId(), -id);
        }
        Screenshot suggested = screenshots(1).getFirst();
        analysisResultRepository.saveAndFlush(
                AnalysisResult.suggested(suggested, null, "제목", null, null, Instant.now()));
        Screenshot fresh = screenshots(1).getFirst();

        assertThat(remaining()).isZero();
        assertThat(analysisRequestService.open(me.getId(), false).items())
                .extracting(AnalysisItem::counted).containsExactly(false, false, true);
        assertThatThrownBy(() -> analysisRequestService.request(me.getId(), List.of(fresh.getId()), false))
                .hasMessage(MESSAGE);

        analysisRequestService.request(me.getId(), List.of(failed.getId(), suggested.getId()), false);
        assertThat(failed.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(suggested.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(remaining()).isZero();
    }

    @Test
    void 화면은_남은_장수를_보여주고_넘는_요청은_서버가_막는다() throws Exception {
        Screenshot screenshot = screenshots(1).getFirst();
        mockMvc.perform(get("/ai").with(user(me)))
                .andExpect(content().string(containsString("하루 <b>20장</b>까지예요")))
                .andExpect(content().string(containsString("data-counted=\"true\"")));
        for (long id = 1; id <= 20; id++) {
            userAiQuota.recordSent(me.getId(), -id);
        }

        mockMvc.perform(get("/ai").with(user(me)))
                .andExpect(content().string(containsString("오늘 <b>0장</b> 남음")))
                .andExpect(content().string(containsString("오늘 AI 분석 <b>한도</b>를 다 썼어요.")));
        mockMvc.perform(post("/ai/request").with(user(me)).with(csrf())
                        .param("item", screenshot.getId().toString()).param("agree", "true"))
                .andExpect(flash().attribute("error", MESSAGE));
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    private int remaining() {
        entityManager.flush();
        return analysisRequestService.open(me.getId(), false).remainingToday();
    }

    private void process(Screenshot screenshot) {
        processService.process(screenshot.getId(), screenshot.getAnalysisRequestId());
    }

    private List<Screenshot> screenshots(int count) {
        User owner = userRepository.findById(me.getId()).orElseThrow();
        List<Screenshot> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            sequence++;
            Screenshot screenshot = Screenshot.upload(owner, "limit-" + sequence + ".png", "image/png",
                    "limit-" + sequence, null, Instant.parse("2026-12-01T00:00:00Z").plusSeconds(sequence));
            entityManager.persist(screenshot);
            list.add(screenshot);
        }
        entityManager.flush();
        return list;
    }

    private static List<Long> ids(List<Screenshot> list) {
        return list.stream().map(Screenshot::getId).toList();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
