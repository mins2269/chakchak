package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.HomeFolder;
import com.chakchak.dto.HomeFolders;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.UserService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class HomeScreenTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired ScreenshotService screenshotService;

    private LoginUser me;
    private LoginUser other;
    private int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 처음에는_빈_안내를_보여주고_모드_버튼은_링크가_아니다() throws Exception {
        home(me).andExpect(content().string(containsString("아직 저장한 스크린샷이 없어요")))
                .andExpect(content().string(matchesPattern("(?s).*id=\"home-counts\"[^>]*hidden.*")))
                .andExpect(content().string(matchesPattern("(?s).*id=\"mode-sort\"[^>]*aria-disabled=\"true\".*")))
                .andExpect(content().string(not(containsString(" href=\"/sort\""))))
                .andExpect(content().string(not(containsString("최근 분류한 폴더"))));
    }

    @Test
    void 분류한_폴더가_없어도_올린_사진이_있으면_모드_버튼을_쓴다() throws Exception {
        upload(me, 0);

        home(me).andExpect(content().string(matchesPattern("(?s).*id=\"empty-none\"[^>]*hidden.*")))
                .andExpect(content().string(containsString("아직 분류한 폴더가 없어요")))
                .andExpect(content().string(containsString(" href=\"/sort\"")))
                .andExpect(content().string(containsString(" href=\"/ai\"")));
    }

    @Test
    void 최근에_올린_사진이_있는_폴더부터_세_개를_보여준다() throws Exception {
        List<Category> categories = categories(me);
        upload(me, 0).organize(categories.get(0));
        upload(me, 5).organize(categories.get(1));
        upload(me, 1).organize(categories.get(2));
        upload(me, 3).organize(categories.get(3));
        // 오래된 사진이 더 있어도 가장 최근 사진으로 정한다.
        upload(me, 30).organize(categories.get(0));
        upload(other, 0).organize(categories(other).get(1));

        HomeFolders folders = screenshotService.recentFolders(me.getId());

        assertThat(folders.cards()).extracting(HomeFolder::name, HomeFolder::count, HomeFolder::lastUploaded)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("쿠폰", 2L, "오늘"),
                        org.assertj.core.groups.Tuple.tuple("공부", 1L, "어제"),
                        org.assertj.core.groups.Tuple.tuple("맛집·장소", 1L, "3일 전"));
        assertThat(folders.more()).isTrue();
        home(me).andExpect(content().string(containsString("folder-stage folders-3")))
                .andExpect(content().string(containsString("보관함에서 전체 보기")))
                .andExpect(content().string(containsString("2장 · 오늘")))
                .andExpect(content().string(not(containsString("일정·신청"))));
    }

    @Test
    void 사진이_있는_카테고리만_폴더로_세고_정리가_끝나면_모드_버튼을_끈다() throws Exception {
        upload(me, 0).organize(categories(me).get(0));
        upload(me, 0).moveToLater();

        HomeFolders folders = screenshotService.recentFolders(me.getId());

        assertThat(folders.cards()).hasSize(1);
        assertThat(folders.more()).isFalse();
        home(me).andExpect(content().string(containsString("folder-stage folders-1")))
                .andExpect(content().string(containsString("<span id=\"later-count\">1</span>")))
                .andExpect(content().string(not(containsString("보관함에서 전체 보기"))))
                .andExpect(content().string(not(containsString(" href=\"/ai\""))));
    }

    private ResultActions home(LoginUser loginUser) throws Exception {
        screenshotRepository.flush();
        return mockMvc.perform(get("/").with(user(loginUser))).andExpect(status().isOk());
    }

    private Screenshot upload(LoginUser owner, int daysAgo) {
        int number = ++sequence;
        User saved = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(saved, "home-" + number + ".png", "image/png",
                "home-" + number, null, Instant.now().minus(Duration.ofDays(daysAgo))));
    }

    private List<Category> categories(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId());
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
