package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.repository.UserRepository;
import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 가입 후 로그인 실패, 같은 브라우저에서 계정을 바꾸는 상황 */
class SignInRecoveryTests extends IntegrationTest {

    private static final String A = "a@example.com";
    private static final String B = "b@example.com";
    private static final String PASSWORD = "password1";
    private static final String COOKIE = "remember-me";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    // 1. 가입은 저장됐는데 로그인에 실패하는 경우

    @Test
    void 가입_후_사용자_조회에_실패하면_로그인_화면으로_안내한다() throws Exception {
        doThrow(new DataAccessResourceFailureException("조회 실패"))
                .when(userDetailsService).loadUserByUsername(B);

        assertGuidedToLogin(mockMvc.perform(signup(B).param(COOKIE, "on")).andReturn());
    }

    @Test
    void 가입_후_로그인_상태_저장에_실패하면_로그인_화면으로_안내한다() throws Exception {
        failToSaveLoginOf(B);

        assertGuidedToLogin(mockMvc.perform(signup(B).param(COOKIE, "on")).andReturn());
    }

    @Test
    void 가입_후_로그인에_실패해도_이전_계정으로_돌아가지_않는다() throws Exception {
        Cookie aCookie = signUpWithRememberMe(A);
        failToSaveLoginOf(B);

        MvcResult result = mockMvc.perform(signup(B).cookie(aCookie)).andReturn();

        assertGuidedToLogin(result);
        assertThat(browserCookie(result, aCookie)).isNull();
        assertThat(tokenCount(A)).isZero();
    }

    // 2. 이전 계정의 자동 로그인 쿠키가 남는 경우

    @Test
    void B가_자동_로그인_없이_가입하면_세션이_만료돼도_A로_돌아가지_않는다() throws Exception {
        Cookie thisDevice = signUpWithRememberMe(A);
        Cookie otherDevice = loginWithRememberMe(A);

        // A의 세션은 만료되고 쿠키만 남은 브라우저
        MvcResult result = mockMvc.perform(signup(B).cookie(thisDevice))
                .andExpect(authenticated().withUsername(B))
                .andReturn();

        assertSwitchedFromA(result, thisDevice, otherDevice);
    }

    @Test
    void B가_자동_로그인_없이_로그인하면_세션이_만료돼도_A로_돌아가지_않는다() throws Exception {
        userService.signUp(B, PASSWORD);
        userService.signUp(A, PASSWORD);
        MvcResult aLogin = mockMvc.perform(login(A).param(COOKIE, "on")).andReturn();
        Cookie thisDevice = aLogin.getResponse().getCookie(COOKIE);
        Cookie otherDevice = loginWithRememberMe(A);

        // A의 세션이 살아 있는 상태에서 로그아웃 없이 B로 로그인
        MvcResult result = mockMvc.perform(login(B)
                        .session((MockHttpSession) aLogin.getRequest().getSession())
                        .cookie(thisDevice))
                .andExpect(authenticated().withUsername(B))
                .andReturn();

        assertSwitchedFromA(result, thisDevice, otherDevice);
    }

    @Test
    void B가_자동_로그인을_켜면_쿠키가_B의_것으로_바뀐다() throws Exception {
        userService.signUp(B, PASSWORD);
        Cookie aCookie = signUpWithRememberMe(A);

        MvcResult result = mockMvc.perform(login(B).param(COOKIE, "on").cookie(aCookie)).andReturn();

        mockMvc.perform(get("/archive").cookie(browserCookie(result, aCookie)))
                .andExpect(authenticated().withUsername(B));
        assertThat(tokenCount(A)).isZero();
        assertThat(tokenCount(B)).isEqualTo(1);
    }

    private void assertGuidedToLogin(MvcResult result) throws Exception {
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login?signup");
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session == null || session.isInvalid()).isTrue();
        assertThat(userRepository.existsByEmail(B)).isTrue();
        assertThat(tokenCount(B)).isZero();
        mockMvc.perform(get("/login?signup"))
                .andExpect(status().isOk())
                .andExpect(unauthenticated())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("가입은 완료됐습니다")));

        // 원인이 사라지면 가입한 계정으로 로그인할 수 있다.
        reset(userDetailsService, securityContextRepository);
        mockMvc.perform(login(B))
                .andExpect(redirectedUrl("/"))
                .andExpect(authenticated().withUsername(B));
    }

    private void assertSwitchedFromA(MvcResult result, Cookie thisDevice, Cookie otherDevice) throws Exception {
        Cookie remaining = browserCookie(result, thisDevice);
        assertThat(remaining).isNull();

        // 세션 없이 다시 접속하면 로그인 화면이다. 이전 쿠키를 다시 보내도 같다.
        mockMvc.perform(get("/archive"))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/archive").cookie(thisDevice))
                .andExpect(redirectedUrl("/login"))
                .andExpect(unauthenticated());

        // A의 다른 기기는 그대로 자동 로그인한다.
        assertThat(tokenCount(A)).isEqualTo(1);
        assertThat(tokenCount(B)).isZero();
        mockMvc.perform(get("/archive").cookie(otherDevice))
                .andExpect(authenticated().withUsername(A));
    }

    /** 응답을 받은 뒤 브라우저에 남는 자동 로그인 쿠키. 같은 이름은 마지막 값이 적용된다. */
    private Cookie browserCookie(MvcResult result, Cookie before) {
        Cookie last = Arrays.stream(result.getResponse().getCookies())
                .filter(cookie -> cookie.getName().equals(COOKIE))
                .reduce(before, (previous, next) -> next);
        return last.getMaxAge() == 0 ? null : last;
    }

    private void failToSaveLoginOf(String email) {
        doThrow(new IllegalStateException("저장 실패")).when(securityContextRepository).saveContext(
                argThat(context -> context != null && context.getAuthentication() != null
                        && email.equals(context.getAuthentication().getName())),
                any(), any());
    }

    private Cookie signUpWithRememberMe(String email) throws Exception {
        return mockMvc.perform(signup(email).param(COOKIE, "on"))
                .andReturn().getResponse().getCookie(COOKIE);
    }

    private Cookie loginWithRememberMe(String email) throws Exception {
        return mockMvc.perform(login(email).param(COOKIE, "on"))
                .andReturn().getResponse().getCookie(COOKIE);
    }

    private MockHttpServletRequestBuilder signup(String email) {
        return post("/signup").with(csrf())
                .param("email", email)
                .param("password", PASSWORD)
                .param("storageAgreed", "true");
    }

    private MockHttpServletRequestBuilder login(String email) {
        return post("/login").with(csrf()).param("email", email).param("password", PASSWORD);
    }

    private int tokenCount(String email) {
        return jdbcTemplate.queryForObject(
                "select count(*) from persistent_logins where username = ?", Integer.class, email);
    }
}
