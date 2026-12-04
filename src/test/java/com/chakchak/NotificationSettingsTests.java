package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.UserService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class NotificationSettingsTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired CategoryService categoryService;
    @Autowired CategoryRepository categoryRepository;
    @Autowired UserRepository userRepository;

    private LoginUser me;
    private LoginUser other;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 새로_가입하면_쿠폰만_알림이_켜져_있고_새_폴더는_꺼져_있다() {
        categoryService.add(me.getId(), "새 폴더");

        assertThat(categories(me)).extracting(Category::getName, Category::isAlertEnabled)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("쿠폰", true),
                        org.assertj.core.groups.Tuple.tuple("일정·신청", false),
                        org.assertj.core.groups.Tuple.tuple("공부", false),
                        org.assertj.core.groups.Tuple.tuple("맛집·장소", false),
                        org.assertj.core.groups.Tuple.tuple("새 폴더", false));
    }

    @Test
    void 알림_설정은_폴더의_상태와_일수를_보여준다() throws Exception {
        mockMvc.perform(get("/settings/notifications").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*aria-pressed=\"true\">\\s*<span>쿠폰</span>.*")))
                .andExpect(content().string(matchesPattern("(?s).*aria-pressed=\"false\">\\s*<span>공부</span>.*")))
                .andExpect(content().string(matchesPattern("(?s).*id=\"notify-days\"[^>]*value=\"3\".*")));
    }

    @Test
    void 폴더_알림을_켜고_끄면_안내한다() throws Exception {
        Category study = categories(me).get(2);

        toggle(me, study, true).andExpect(redirectedUrl("/settings/notifications"))
                .andExpect(flash().attribute("notice", containsString("공부 알림을 켰어요")));
        assertThat(study.isAlertEnabled()).isTrue();

        toggle(me, study, false).andExpect(flash().attribute("notice", containsString("저장한 날짜는 보관해요")));
        assertThat(study.isAlertEnabled()).isFalse();
    }

    @Test
    void 다른_사람의_폴더_알림은_바꾸지_못한다() throws Exception {
        Category theirs = categories(other).get(1);

        toggle(me, theirs, true).andExpect(status().isNotFound());

        assertThat(theirs.isAlertEnabled()).isFalse();
    }

    @Test
    void 알림_일수는_1일부터_30일까지다() throws Exception {
        for (String days : new String[] {"1", "30"}) {
            days(days).andExpect(flash().attributeExists("message"));
            assertThat(userRepository.findById(me.getId()).orElseThrow().getNotifyDays())
                    .isEqualTo(Integer.parseInt(days));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "31", "-1", "", "삼일", "99999999999"})
    void 범위를_벗어난_알림_일수는_저장하지_않는다(String days) throws Exception {
        days(days).andExpect(flash().attribute("error", containsString("1일부터 30일까지")));

        assertThat(userRepository.findById(me.getId()).orElseThrow().getNotifyDays()).isEqualTo(3);
    }

    @Test
    void CSRF_토큰이_없으면_바꾸지_않는다() throws Exception {
        mockMvc.perform(post("/settings/notifications/days").param("days", "5").with(user(me)))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions toggle(LoginUser loginUser, Category category,
                                                                      boolean enabled) throws Exception {
        return mockMvc.perform(post("/settings/notifications/folders/{id}", category.getId())
                .param("enabled", Boolean.toString(enabled)).with(user(loginUser)).with(csrf()));
    }

    private org.springframework.test.web.servlet.ResultActions days(String value) throws Exception {
        return mockMvc.perform(post("/settings/notifications/days").param("days", value).with(user(me)).with(csrf()));
    }

    private List<Category> categories(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId());
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
