package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.dto.OrganizeItem;
import com.chakchak.service.LibraryService;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** '미정리'는 홈의 장수와 사용자 모드가 같은 기준을 쓴다. */
class UnorganizedTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired LibraryService libraryService;
    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired ScreenshotService screenshotService;
    @Autowired EntityManager entityManager;

    private LoginUser me;
    private int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "me@example.com", "me@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
    }

    @Test
    void 검토_대기와_미정리_두_장은_홈과_직접_정리_모두_두_장이다() throws Exception {
        Screenshot reviewing = reviewPending();
        Screenshot plain = screenshot();

        assertThat(screenshotService.summarize(me.getId()).unorganized()).isEqualTo(2);
        assertThat(libraryService.toOrganize(me.getId(), List.of())).extracting(OrganizeItem::id)
                .containsExactly(reviewing.getId(), plain.getId());
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("<span id=\"unorganized-count\">2</span>")));
    }

    @Test
    void 검토_대기를_직접_정리하면_AI_제안은_적용하지_않는다() throws Exception {
        Screenshot reviewing = reviewPending();
        Category chosen = categories().get(2);

        mockMvc.perform(post("/organize/{id}", reviewing.getId()).with(user(me)).with(csrf())
                        .param("categoryId", chosen.getId().toString()).param("title", "내 제목"))
                .andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();

        Screenshot saved = screenshotRepository.findById(reviewing.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(saved.getCategory().getId()).isEqualTo(chosen.getId());
        assertThat(saved.getTitle()).isEqualTo("내 제목");
        assertThat(saved.getTags()).isEmpty();
        assertThat(analysisResultRepository.findById(reviewing.getId()).orElseThrow().isApplied()).isFalse();
        assertThat(screenshotService.summarize(me.getId()).unorganized()).isZero();
    }

    @Test
    void 분석_중은_장수에는_넣고_넘겨_보는_대상에서는_뺀다() {
        screenshot().startAnalysis(null, "request-a", Instant.now());
        screenshot();

        assertThat(screenshotService.summarize(me.getId()).unorganized()).isEqualTo(2);
        assertThat(libraryService.toOrganize(me.getId(), List.of())).hasSize(1);
    }

    @Test
    void 분석_중인_사진만_남으면_직접_정리할_것이_없다고_알린다() throws Exception {
        screenshot().startAnalysis(null, "request-b", Instant.now());
        screenshotRepository.flush();

        mockMvc.perform(get("/organize").with(user(me)))
                .andExpect(content().string(containsString("정리할 <b>사진</b>이 없어요.")))
                .andExpect(content().string(containsString("href=\"/\">홈으로</a>")));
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
                screenshot, categories().get(0), "AI가 붙인 제목", null, null, BASE));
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
