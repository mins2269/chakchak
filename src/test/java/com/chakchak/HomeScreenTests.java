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

    private static final String SORT_OFF = "(?s).*id=\"sort-open\"[^>]*disabled=\"disabled\".*";
    private static final String UPLOAD_SECONDARY = "(?s).*id=\"upload-button\" class=\"btn upload-button btn-secondary\".*";

    @Test
    void 처음에는_빈_안내를_보여주고_올리기가_주_버튼이다() throws Exception {
        home(me).andExpect(content().string(containsString("아직 저장한 스크린샷이 없어요")))
                .andExpect(content().string(not(containsString("최근 분류한 폴더"))))
                .andExpect(content().string(matchesPattern("(?s).*id=\"home-counts\"[^>]*hidden.*")))
                .andExpect(content().string(matchesPattern(SORT_OFF)))
                .andExpect(content().string(not(matchesPattern(UPLOAD_SECONDARY))));
    }

    @Test
    void 분류한_폴더가_없어도_올린_사진이_있으면_정리하기가_주_버튼이다() throws Exception {
        upload(me, 0);

        home(me).andExpect(content().string(matchesPattern("(?s).*id=\"empty-none\"[^>]*hidden.*")))
                .andExpect(content().string(containsString("아직 분류한 폴더가 없어요")))
                .andExpect(content().string(not(containsString("최근 분류한 폴더"))))
                .andExpect(content().string(containsString("<span id=\"unorganized-count\">1</span>")))
                .andExpect(content().string(not(matchesPattern(SORT_OFF))))
                .andExpect(content().string(matchesPattern(UPLOAD_SECONDARY)));
    }

    @Test
    void 정리하기는_두_모드를_고르는_선택_창을_연다() throws Exception {
        home(me).andExpect(content().string(containsString("data-sheet-open=\"sort-sheet\"")))
                .andExpect(content().string(matchesPattern("(?s).*id=\"sort-sheet\" class=\"sheet-layer\" hidden.*")))
                .andExpect(content().string(containsString("role=\"dialog\" aria-modal=\"true\"")))
                .andExpect(content().string(containsString("어떻게 정리할까요?")))
                .andExpect(content().string(containsString("AI가 알아서 분류하고 만료일을 읽어요")))
                .andExpect(content().string(containsString("한 장씩 넘기면서 직접 분류해요")));
    }

    @Test
    void 홈에는_폴더_카드와_미정리_장수만_둔다() throws Exception {
        upload(me, 0).organize(categories(me).get(0));

        home(me).andExpect(content().string(containsString("<p class=\"folders-label\">최근 분류한 폴더</p>")))
                .andExpect(content().string(not(containsString("보관함에서 전체 보기"))))
                .andExpect(content().string(not(containsString("10MB까지"))))
                .andExpect(content().string(not(containsString("나중에"))))
                .andExpect(content().string(containsString("accept=\"image/jpeg,image/png,image/webp\"")));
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
        home(me).andExpect(content().string(containsString("folder-stage folders-3")))
                .andExpect(content().string(containsString("2장 · 오늘")))
                .andExpect(content().string(not(containsString("일정·신청"))));
    }

    @Test
    void 사진이_있는_카테고리만_폴더로_세고_나중에_항목도_정리할_수_있다() throws Exception {
        upload(me, 0).organize(categories(me).get(0));
        upload(me, 0).moveToLater();

        assertThat(screenshotService.recentFolders(me.getId()).cards()).hasSize(1);
        home(me).andExpect(content().string(containsString("folder-stage folders-1")))
                .andExpect(content().string(not(matchesPattern(SORT_OFF))));
    }

    @Test
    void 폴더_카드는_가장_최근에_올린_본인_사진을_대표로_쓴다() throws Exception {
        Category mine = categories(me).get(0);
        Screenshot old = upload(me, 5);
        Screenshot recent = upload(me, 1);
        old.organize(mine);
        recent.organize(mine);
        Screenshot theirs = upload(other, 0);
        theirs.organize(categories(other).get(0));

        assertThat(screenshotService.recentFolders(me.getId()).cards())
                .extracting(HomeFolder::coverId).containsExactly(recent.getId());
        home(me).andExpect(content().string(containsString("src=\"/screenshots/" + recent.getId() + "/image\" alt=\"\"")))
                .andExpect(content().string(not(containsString("/screenshots/" + old.getId() + "/image"))))
                .andExpect(content().string(not(containsString("/screenshots/" + theirs.getId() + "/image"))))
                .andExpect(content().string(not(containsString("loading=\"lazy\""))));
        mockMvc.perform(get("/screenshots/{id}/image", theirs.getId()).with(user(me)))
                .andExpect(status().isNotFound());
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
