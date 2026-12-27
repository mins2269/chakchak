package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.chakchak.domain.User;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.GoogleSession;
import com.chakchak.service.CategoryService;
import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 구글 로그인과 가입. 구글의 응답만 가짜다. */
class GoogleLoginTests extends IntegrationTest {

    private static final String EMAIL = "tester@example.com";
    private static final String COOKIE = "remember-me";
    /** 로그인해야 열리는 화면 */
    private static final List<String> PROTECTED = List.of("/archive", "/archive/unsorted", "/categories",
            "/notifications", "/settings", "/settings/withdraw", "/settings/notifications", "/settings/ai", "/welcome",
            "/search", "/pick", "/organize", "/ai", "/screenshots/1/image", "/screenshots/1/thumbnail");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryService categoryService;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void 로그인하지_않으면_로그인_화면으로_보낸다() throws Exception {
        for (String url : PROTECTED) {
            mockMvc.perform(get(url)).andExpect(redirectedUrl("/login"));
        }
    }

    @Test
    void 로그인_화면에는_구글_버튼과_자동_로그인만_있고_가입_주소도_여기로_온다() throws Exception {
        mockMvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Google로 계속하기")))
                .andExpect(content().string(matchesPattern("(?s).*name=\"remember-me\"[^>]*checked.*")))
                .andExpect(content().string(not(containsString("type=\"password\""))))
                .andExpect(content().string(not(containsString("type=\"email\""))));
        mockMvc.perform(get("/signup")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/login").with(csrf()).param("email", EMAIL).param("password", "password1"))
                .andExpect(unauthenticated());
    }

    @Test
    void 구글로_보낼_때_state_nonce_PKCE를_붙이고_이메일만_요청한다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/auth/google").with(csrf()).session(session))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));

        Map<String, String> query = authorizationQuery(session);

        assertThat(query).containsKeys("state", "nonce", "code_challenge");
        assertThat(query.get("redirect_uri")).endsWith("/login/oauth2/code/google");
        assertThat(query.get("scope")).contains("openid").contains("email").doesNotContain("profile");
        assertThat(query.get("prompt")).isEqualTo("select_account");
    }

    @Test
    void 처음_온_사람은_동의하기_전에_어떤_보호_화면도_열지_못하고_계정도_없다() throws Exception {
        MvcResult back = googleSignIn(EMAIL, true, new MockHttpSession());

        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/join");
        assertThat(back.getResponse().getCookie(COOKIE)).isNull();
        MockHttpSession session = (MockHttpSession) back.getRequest().getSession(false);
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
        for (String url : PROTECTED) {
            mockMvc.perform(get(url).session(session))
                    .andExpect(redirectedUrl("/login")).andExpect(unauthenticated());
        }
        mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session)).andExpect(redirectedUrl("/login"));
        assertThat(userRepository.count()).isZero();
        mockMvc.perform(get("/join").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(EMAIL)))
                .andExpect(content().string(containsString("이미지 저장에 동의")));
    }

    @Test
    void 동의하면_가입하고_새_세션_ID로_로그인하며_30일_자동_로그인한다() throws Exception {
        MvcResult back = googleSignIn("  Tester@Example.COM ", true, new MockHttpSession());
        MockHttpSession session = (MockHttpSession) back.getRequest().getSession(false);
        String before = session.getId();

        MvcResult joined = mockMvc.perform(post("/join").with(csrf()).with(withValidSessionCookie())
                        .session(session).param("storageAgreed", "true"))
                .andExpect(redirectedUrl("/welcome"))
                .andExpect(authenticated().withUsername(EMAIL))
                .andReturn();

        MockHttpSession after = (MockHttpSession) joined.getRequest().getSession(false);
        assertThat(after.getId()).isNotEqualTo(before);
        Cookie cookie = joined.getResponse().getCookie(COOKIE);
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getMaxAge()).isEqualTo(30 * 24 * 60 * 60);
        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(user.getGoogleSub()).isNotBlank();
        assertThat(user.getStorageAgreedAt()).isNotNull();
        assertThat(user.getAiAgreedAt()).isNull();
        assertThat(categoryService.findMine(user.getId())).extracting("name")
                .containsExactly("쿠폰", "일정·신청", "공부", "맛집·장소");
        mockMvc.perform(get("/archive").session(after)).andExpect(status().isOk());
        mockMvc.perform(get("/archive").cookie(cookie)).andExpect(authenticated().withUsername(EMAIL));
    }

    @Test
    void 가입한_계정은_구글_번호로_찾아_새_세션_ID로_로그인한다() throws Exception {
        userService.signUp(sub(EMAIL), EMAIL);
        MockHttpSession session = new MockHttpSession();
        String before = session.getId();

        // 구글의 이메일이 바뀌어도 같은 계정이다.
        mockMvc.perform(post("/auth/google").with(csrf()).session(session));
        MvcResult back = returnFromGoogle(sub(EMAIL), "renamed@example.com", session);

        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/");
        MockHttpSession after = (MockHttpSession) back.getRequest().getSession(false);
        assertThat(after.getId()).isNotEqualTo(before);
        assertThat(back.getResponse().getCookie(COOKIE)).isNull();
        mockMvc.perform(get("/archive").session(after)).andExpect(authenticated().withUsername(EMAIL));
        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void state가_다르거나_nonce가_다르거나_확인되지_않은_이메일이면_로그인하지_않는다() throws Exception {
        userService.signUp(sub(EMAIL), EMAIL);
        for (String broken : List.of("state", "nonce", "email")) {
            MockHttpSession session = new MockHttpSession();
            mockMvc.perform(post("/auth/google").with(csrf()).session(session));
            Map<String, String> query = authorizationQuery(session);
            fakeGoogle(sub(EMAIL), EMAIL, !broken.equals("email"),
                    broken.equals("nonce") ? "other-nonce" : query.get("nonce"));

            MvcResult back = callback(session, broken.equals("state") ? "other-state" : query.get("state"));

            assertThat(back.getResponse().getRedirectedUrl()).as(broken).isEqualTo("/login?error");
            mockMvc.perform(get("/archive").session((MockHttpSession) back.getRequest().getSession()))
                    .andExpect(redirectedUrl("/login"));
        }
    }

    @Test
    void 같은_이메일의_다른_구글_계정은_합치지_않는다() throws Exception {
        userService.signUp(sub(EMAIL), EMAIL);
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/auth/google").with(csrf()).session(session));

        MvcResult back = returnFromGoogle("another-sub", EMAIL, session);

        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/login?taken");
        assertThat(userRepository.count()).isEqualTo(1);
        mockMvc.perform(get("/login?taken"))
                .andExpect(content().string(containsString("이미 다른 Google 계정")));
    }

    @Test
    void 로그인한_채_처음_보는_구글_계정으로_돌아오면_이전_로그인은_끝난다() throws Exception {
        MvcResult a = googleSignUp("a@example.com", true);
        MockHttpSession session = (MockHttpSession) a.getRequest().getSession(false);

        MvcResult back = googleSignIn("b@example.com", false, session, a.getResponse().getCookie(COOKIE));

        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/join");
        mockMvc.perform(get("/archive").session((MockHttpSession) back.getRequest().getSession(false)))
                .andExpect(redirectedUrl("/login"));
        assertThat(tokenCount("a@example.com")).isZero();
    }

    @Test
    void 동의_없이_또는_구글을_거치지_않고는_가입할_수_없다() throws Exception {
        mockMvc.perform(get("/join")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/join").with(csrf()).param("storageAgreed", "true")).andExpect(redirectedUrl("/login"));
        MockHttpSession session = (MockHttpSession) googleSignIn(EMAIL, false, new MockHttpSession())
                .getRequest().getSession(false);

        mockMvc.perform(post("/join").with(csrf()).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("동의해야 가입")))
                .andExpect(unauthenticated());
        mockMvc.perform(post("/join").session(session).param("storageAgreed", "true"))
                .andExpect(status().isForbidden());

        // 10분이 지난 대기는 쓰지 않는다.
        GoogleSession.waitForConsent(session, new GoogleSession.PendingSignup(sub(EMAIL), EMAIL, false,
                Instant.now().minus(GoogleSession.PENDING_VALIDITY)));
        mockMvc.perform(post("/join").with(csrf()).session(session).param("storageAgreed", "true"))
                .andExpect(redirectedUrl("/login"));
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void 가입_요청은_IP마다_1시간에_10번까지_받는다() throws Exception {
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/join").with(csrf()));
        }

        mockMvc.perform(post("/join").with(csrf())).andExpect(redirectedUrl("/join?blocked"));
    }

    @Test
    void 로그아웃하면_모든_기기의_토큰을_지운다() throws Exception {
        Cookie otherDevice = googleSignUp(EMAIL, true).getResponse().getCookie(COOKIE);
        MvcResult thisDevice = googleSignIn(EMAIL, true, new MockHttpSession());
        assertThat(tokenCount(EMAIL)).isEqualTo(2);

        mockMvc.perform(post("/logout").with(csrf())
                        .session((MockHttpSession) thisDevice.getRequest().getSession())
                        .cookie(thisDevice.getResponse().getCookie(COOKIE)))
                .andExpect(redirectedUrl("/login?logout"))
                .andExpect(unauthenticated());

        assertThat(tokenCount(EMAIL)).isZero();
        mockMvc.perform(get("/archive").cookie(otherDevice)).andExpect(redirectedUrl("/login"));
    }

    private int tokenCount(String email) {
        return jdbcTemplate.queryForObject(
                "select count(*) from persistent_logins where username = ?", Integer.class, email);
    }
}
