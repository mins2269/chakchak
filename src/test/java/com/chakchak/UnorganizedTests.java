package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.ApplyItem;
import com.chakchak.dto.SortItem;
import com.chakchak.dto.SortSession;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ApplyService;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.SortService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** '미정리'는 홈의 장수와 사용자 모드가 같은 기준을 쓴다. */
class UnorganizedTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired ScreenshotService screenshotService;
    @Autowired SortService sortService;
    @Autowired ApplyService applyService;
    @Autowired EntityManager entityManager;

    private LoginUser me;
    private int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("me@example.com", "password1");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
    }

    @Test
    void 검토_대기와_미정리_두_장은_홈과_사용자_모드_모두_두_장이다() throws Exception {
        Screenshot reviewing = reviewPending();
        Screenshot plain = screenshot();

        assertThat(screenshotService.summarize(me.getId()).unorganized()).isEqualTo(2);
        SortSession session = sortService.open(me.getId(), false);
        assertThat(session.items()).extracting(SortItem::id).containsExactly(reviewing.getId(), plain.getId());
        // 검토 대기의 입력칸은 비어 있고 AI 제안을 채우지 않는다.
        assertThat(session.items().getFirst()).satisfies(item -> {
            assertThat(item.categoryId()).isNull();
            assertThat(item.tags()).isEmpty();
            assertThat(item.memo()).isEmpty();
        });
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("<span id=\"unorganized-count\">2</span>")));
        mockMvc.perform(get("/sort").with(user(me)))
                // 모두 넘겨 볼 수 있으면 장수 안내가 없다.
                .andExpect(content().string(not(containsString("분석 중"))))
                .andExpect(content().string(not(containsString("임시 저장 "))))
                .andExpect(content().string(not(containsString("AI가 붙인"))));
    }

    @Test
    void 검토_대기를_직접_정리하면_AI_제안은_적용하지_않는다() throws Exception {
        Screenshot reviewing = reviewPending();
        Category chosen = categories().get(2);

        mockMvc.perform(put("/screenshots/{id}/draft", reviewing.getId()).with(user(me)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":%d,\"tags\":\"\",\"memo\":\"\",\"action\":\"ORGANIZE\"}"
                                .formatted(chosen.getId())))
                .andExpect(status().isNoContent());
        entityManager.flush();
        var item = sortService.result(me.getId(), false).items().getFirst();
        applyService.apply(me.getId(), List.of(new ApplyItem(item.id(), item.version())));
        entityManager.flush();
        entityManager.clear();

        Screenshot saved = screenshotRepository.findById(reviewing.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(saved.getCategory().getId()).isEqualTo(chosen.getId());
        assertThat(saved.getTitle()).isNull();
        assertThat(saved.getTags()).isEmpty();
        assertThat(analysisResultRepository.findById(reviewing.getId()).orElseThrow().isApplied()).isFalse();
        assertThat(screenshotService.summarize(me.getId()).unorganized()).isZero();
    }

    @Test
    void 분석_중은_장수에는_넣고_넘겨_보는_대상에서는_뺀다() throws Exception {
        screenshot().startAnalysis(null, "request-a", Instant.now());
        screenshot();

        assertThat(screenshotService.summarize(me.getId()).unorganized()).isEqualTo(2);
        SortSession session = sortService.open(me.getId(), false);
        assertThat(session.items()).hasSize(1);
        assertThat(session.analyzingCount()).isEqualTo(1);
        mockMvc.perform(get("/sort").with(user(me)))
                .andExpect(content().string(containsString("분석 중 1장은 끝나면 정리할 수 있어요.")));
    }

    @Test
    void 분석_중인_사진만_남으면_안내와_홈으로_버튼을_보여준다() throws Exception {
        screenshot().startAnalysis(null, "request-b", Instant.now());
        screenshotRepository.flush();

        mockMvc.perform(get("/sort").with(user(me)))
                .andExpect(content().string(containsString("분석 중인 사진이 1장 있어요. 끝나면 정리할 수 있어요.")))
                .andExpect(content().string(containsString("href=\"/\">홈으로</a>")))
                .andExpect(content().string(not(containsString("정리할 스크린샷이 없습니다."))));
    }

    @Test
    void 검토_대기는_새로_분석을_시작할_수_없다() {
        Screenshot reviewing = reviewPending();

        assertThatThrownBy(() -> reviewing.startAnalysis(null, "request-c", Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }

    private Screenshot reviewPending() {
        Screenshot screenshot = screenshot();
        AnalysisResult result = analysisResultRepository.saveAndFlush(AnalysisResult.suggested(
                screenshot, categories().get(0), "AI가 붙인 제목", "AI가 붙인 태그", null, null, BASE));
        screenshot.reviewExisting(result);
        return screenshot;
    }

    private Screenshot screenshot() {
        int number = ++sequence;
        User saved = userRepository.findById(me.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(saved, "unsorted-" + number + ".png", "image/png",
                "unsorted-" + number, null, BASE.plusSeconds(number)));
    }

    private List<Category> categories() {
        return categoryRepository.findAllByUserIdOrderById(me.getId());
    }
}
