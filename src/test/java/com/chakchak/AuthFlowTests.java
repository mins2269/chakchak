package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.User;
import com.chakchak.repository.UserRepository;
import com.chakchak.service.CategoryService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class AuthFlowTests extends IntegrationTest {

    private static final String EMAIL = "tester@example.com";
    private static final String PASSWORD = "password1";
    private static final String COOKIE = "remember-me";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired CategoryService categoryService;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void 로그인하지_않으면_로그인_화면으로_보낸다() throws Exception {
        mockMvc.perform(get("/archive"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void 가입과_로그인_화면은_자동_로그인이_기본_선택이다() throws Exception {
        for (String url : new String[] {"/login", "/signup"}) {
            mockMvc.perform(get(url))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.matchesPattern(
                            "(?s).*name=\"remember-me\"[^>]*checked.*")));
        }
    }

    @Test
    void 입력칸에는_안내_문구를_두고_비밀번호_조건은_가입에만_보여준다() throws Exception {
        for (String url : new String[] {"/login", "/signup"}) {
            mockMvc.perform(get(url))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("placeholder=\"이메일 입력\"")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("placeholder=\"비밀번호 입력\"")));
        }
        mockMvc.perform(get("/signup"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"password-rule\"")));
        mockMvc.perform(get("/login"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("password-rule"))));
    }

    @Test
    void 가입하면_바로_로그인하고_30일_자동_로그인한다() throws Exception {
        MvcResult result = mockMvc.perform(signup("  Tester@Example.COM ", PASSWORD).param(COOKIE, "on"))
                .andExpect(redirectedUrl("/welcome"))
                .andExpect(authenticated().withUsername(EMAIL))
                .andReturn();

        Cookie cookie = result.getResponse().getCookie(COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getMaxAge()).isEqualTo(30 * 24 * 60 * 60);
        assertThat(tokenCount(EMAIL)).isEqualTo(1);

        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, user.getPasswordHash())).isTrue();
        assertThat(user.getStorageAgreedAt()).isNotNull();
        assertThat(user.getAiAgreedAt()).isNull();
        assertThat(user.getNotifyDays()).isEqualTo(3);
        assertThat(categoryService.findMine(user.getId())).extracting("name")
                .containsExactly("쿠폰", "일정·신청", "공부", "맛집·장소");

        // 가입 때 만든 세션으로 홈에 접근한다.
        mockMvc.perform(get("/archive").session((MockHttpSession) result.getRequest().getSession()))
                .andExpect(status().isOk());
    }

    @Test
    void 자동_로그인을_끄면_토큰을_만들지_않는다() throws Exception {
        MvcResult result = mockMvc.perform(signup(EMAIL, PASSWORD))
                .andExpect(authenticated())
                .andReturn();

        assertThat(result.getResponse().getCookie(COOKIE)).isNull();
        assertThat(tokenCount(EMAIL)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "pass1",                                            // 8자 미만
            "passwordonly",                                     // 숫자 없음
            "123456789",                                        // 영문 없음
            "a1aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", // 65자
            "a1가가가가가가가가가가가가가가가가가가가가가가가가" // 64자 이하지만 72바이트 초과
    })
    void 규칙에_맞지_않는_비밀번호는_거절한다(String password) throws Exception {
        mockMvc.perform(signup(EMAIL, password))
                .andExpect(status().isOk())
                .andExpect(model().hasErrors())
                .andExpect(unauthenticated());
        assertThat(userRepository.existsByEmail(EMAIL)).isFalse();
    }

    @Test
    void 이미지_저장에_동의하지_않으면_가입할_수_없다() throws Exception {
        mockMvc.perform(post("/signup").with(csrf()).param("email", EMAIL).param("password", PASSWORD))
                .andExpect(model().attributeHasFieldErrors("signupRequest", "storageAgreed"))
                .andExpect(unauthenticated());
        assertThat(userRepository.existsByEmail(EMAIL)).isFalse();
    }

    @Test
    void 대소문자만_다른_이메일도_중복이다() throws Exception {
        mockMvc.perform(signup(EMAIL, PASSWORD));

        mockMvc.perform(signup("TESTER@example.com", PASSWORD))
                .andExpect(model().attributeHasFieldErrors("signupRequest", "email"))
                .andExpect(unauthenticated());
    }

    @Test
    void CSRF_토큰이_없으면_가입과_로그아웃을_거절한다() throws Exception {
        mockMvc.perform(post("/signup").param("email", EMAIL).param("password", PASSWORD))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/logout")).andExpect(status().isForbidden());
    }

    @Test
    void 이메일은_대소문자와_공백에_상관없이_로그인한다() throws Exception {
        mockMvc.perform(signup(EMAIL, PASSWORD));

        mockMvc.perform(login(" Tester@example.com ", PASSWORD))
                .andExpect(redirectedUrl("/"))
                .andExpect(authenticated().withUsername(EMAIL));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "wrongpass1",
            "a1aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void 비밀번호가_틀리면_로그인에_실패한다(String password) throws Exception {
        mockMvc.perform(signup(EMAIL, PASSWORD));

        mockMvc.perform(login(EMAIL, password))
                .andExpect(redirectedUrl("/login?error"))
                .andExpect(unauthenticated());
    }

    @Test
    void 쿠키만으로_다시_로그인한다() throws Exception {
        mockMvc.perform(signup(EMAIL, PASSWORD));
        Cookie cookie = loginCookie();

        mockMvc.perform(get("/archive").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(authenticated().withUsername(EMAIL));
    }

    @Test
    void 로그아웃하면_모든_기기의_토큰을_지운다() throws Exception {
        mockMvc.perform(signup(EMAIL, PASSWORD));
        mockMvc.perform(signup("other@example.com", PASSWORD).param(COOKIE, "on"));
        Cookie otherDevice = loginCookie();
        MvcResult thisDevice = mockMvc.perform(login(EMAIL, PASSWORD).param(COOKIE, "on")).andReturn();
        assertThat(tokenCount(EMAIL)).isEqualTo(2);

        mockMvc.perform(post("/logout").with(csrf())
                        .session((MockHttpSession) thisDevice.getRequest().getSession())
                        .cookie(thisDevice.getResponse().getCookie(COOKIE)))
                .andExpect(redirectedUrl("/login?logout"))
                .andExpect(unauthenticated());

        assertThat(tokenCount(EMAIL)).isZero();
        assertThat(tokenCount("other@example.com")).isEqualTo(1);
        mockMvc.perform(get("/archive").cookie(otherDevice))
                .andExpect(redirectedUrl("/login"))
                .andExpect(unauthenticated());
    }

    private Cookie loginCookie() throws Exception {
        return mockMvc.perform(login(EMAIL, PASSWORD).param(COOKIE, "on"))
                .andReturn().getResponse().getCookie(COOKIE);
    }

    private MockHttpServletRequestBuilder signup(String email, String password) {
        return post("/signup").with(csrf())
                .param("email", email)
                .param("password", password)
                .param("storageAgreed", "true");
    }

    private MockHttpServletRequestBuilder login(String email, String password) {
        return post("/login").with(csrf()).param("email", email).param("password", password);
    }

    private int tokenCount(String email) {
        return jdbcTemplate.queryForObject(
                "select count(*) from persistent_logins where username = ?", Integer.class, email);
    }
}
