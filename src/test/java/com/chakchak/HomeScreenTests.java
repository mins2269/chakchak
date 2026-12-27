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
import com.chakchak.dto.Folder;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.LibraryService;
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
    @Autowired LibraryService libraryService;

    private LoginUser me;
    private LoginUser other;
    private int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    private static final String ASK = "data-sheet-open=\"ask\"";

    @Test
    void 처음에는_빈_안내를_보여주고_퍼키를_눌러도_창이_없다() throws Exception {
        home(me).andExpect(content().string(containsString("정리할 사진이<br>없어요.")))
                .andExpect(content().string(containsString("새 <b>스크린샷</b>을 올려 주세요")))
                .andExpect(content().string(not(containsString(ASK))))
                .andExpect(content().string(not(containsString("id=\"ask\""))))
                .andExpect(content().string(containsString("아직 <b>정리한</b> 스크린샷이 없어요")))
                .andExpect(content().string(containsString("곧 <b>만료</b>되는 항목이 없어요")))
                .andExpect(content().string(containsString("accept=\"image/jpeg,image/png,image/webp\"")));
    }

    @Test
    void 미정리가_있으면_장수를_보여주고_퍼키가_선택_창을_연다() throws Exception {
        upload(me, 0);
        upload(me, 0).moveToLater();
        upload(other, 0);

        home(me).andExpect(content().string(containsString("<span id=\"unorganized-count\">2</span>장")))
                .andExpect(content().string(containsString(ASK)))
                .andExpect(content().string(matchesPattern("(?s).*id=\"ask\" class=\"sheet-layer ask-layer\" hidden.*")))
                .andExpect(content().string(containsString("어떻게 정리할까요?")))
                .andExpect(content().string(containsString("href=\"/ai\">퍼키에게 맡기기")))
                .andExpect(content().string(containsString("href=\"/pick\">직접 정리하기")));
    }

    @Test
    void 떠다니는_사진은_최신_세_장이고_나머지는_장수로_보여준다() throws Exception {
        Screenshot oldest = upload(me, 9);
        Screenshot a = upload(me, 3);
        Screenshot b = upload(me, 2);
        Screenshot c = upload(me, 1);
        Screenshot theirs = upload(other, 0);

        home(me).andExpect(content().string(containsString("/screenshots/" + a.getId() + "/thumbnail")))
                .andExpect(content().string(containsString("/screenshots/" + b.getId() + "/thumbnail")))
                .andExpect(content().string(containsString("/screenshots/" + c.getId() + "/thumbnail")))
                .andExpect(content().string(containsString(">+1</a>")))
                .andExpect(content().string(not(containsString("/screenshots/" + oldest.getId() + "/"))))
                .andExpect(content().string(not(containsString("/screenshots/" + theirs.getId() + "/"))));
    }

    @Test
    void 떠다니는_사진은_사진_정보로_가고_장수_카드는_미정리로_간다() throws Exception {
        upload(me, 9);
        upload(me, 3);
        upload(me, 2);
        Screenshot newest = upload(me, 1);
        String detail = "/archive/screenshots/" + newest.getId();

        home(me).andExpect(content().string(containsString("href=\"" + detail + "?from=home\"")))
                .andExpect(content().string(containsString("float-more glass\" href=\"/archive/unsorted\"")));
        // 홈에서 연 사진 정보는 홈으로 돌아간다.
        mockMvc.perform(get(detail).param("from", "home").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("aria-label=\"홈으로\"")))
                .andExpect(content().string(not(containsString("aria-label=\"미정리로\""))));
    }

    @Test
    void 패널에는_최근_폴더_네_개와_본인의_정리한_사진을_보여준다() throws Exception {
        List<Category> categories = categories(me);
        Screenshot mine = upload(me, 0);
        mine.organize(categories.get(0));
        upload(me, 5).organize(categories.get(1));
        Screenshot theirs = upload(other, 0);
        theirs.organize(categories(other).get(2));

        home(me).andExpect(content().string(containsString("/archive/categories/" + categories.get(0).getId())))
                .andExpect(content().string(containsString("/archive/categories/" + categories.get(1).getId())))
                .andExpect(content().string(not(containsString("/archive/categories/" + categories.get(2).getId()))))
                .andExpect(content().string(containsString("href=\"/archive/screenshots/" + mine.getId() + "\"")))
                .andExpect(content().string(not(containsString("/archive/screenshots/" + theirs.getId() + "\""))));
        mockMvc.perform(get("/screenshots/{id}/image", theirs.getId()).with(user(me)))
                .andExpect(status().isNotFound());
    }

    @Test
    void 최근에_정리한_사진이_있는_폴더부터_센다() throws Exception {
        List<Category> categories = categories(me);
        upload(me, 0).organize(categories.get(0));
        upload(me, 30).organize(categories.get(0));
        upload(me, 1).organize(categories.get(2));
        upload(other, 0).organize(categories(other).get(1));
        screenshotRepository.flush();

        assertThat(libraryService.home(me.getId()).recentFolders())
                .extracting(Folder::name, Folder::count)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("쿠폰", 2L),
                        org.assertj.core.groups.Tuple.tuple("공부", 1L));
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
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
