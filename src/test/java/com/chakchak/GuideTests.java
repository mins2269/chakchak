package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class GuideTests extends IntegrationTest {

    private static final String EMAIL = "guide@example.com";
    private static final String GUIDE = "class=\"guide-dim\"";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired EntityManager entityManager;

    private UserDetails me;
    private Cookie cookie;

    @BeforeEach
    void signUp() {
        userService.signUp(EMAIL, "password1");
        me = userDetailsService.loadUserByUsername(EMAIL);
    }

    @Test
    void 새_계정은_화면마다_처음_한_번_안내를_본다() throws Exception {
        String[][] steps = {{"/", "홈"}, {"/", "끌어올려 보기"}, {"/archive", "보관함"},
                {"/notifications", "알림"}, {"/settings", "설정"}};
        for (String[] step : steps) {
            assertThat(open(step[0])).contains(GUIDE, "guide-title\">" + step[1] + "</h2>", "inert=\"inert\"");
        }
        for (String[] step : steps) {
            assertThat(open(step[0])).doesNotContain(GUIDE, "inert=");
        }
    }

    @Test
    void 다음은_다섯_단계를_차례로_보여주고_마지막은_시작하기만_있다() throws Exception {
        open("/archive");
        open("/");

        press("/guide/next", "HOME", "/");
        assertThat(open("/")).contains("끌어올려 보기", "건너뛰기", "다음");
        press("/guide/next", "DRAWER", "/archive");
        assertThat(open("/archive")).contains("guide-title\">보관함</h2>");

        press("/guide/next", "ARCHIVE", "/notifications");
        press("/guide/next", "NOTIFICATIONS", "/settings");
        assertThat(open("/settings")).contains("guide-title\">설정</h2>", "시작하기").doesNotContain("건너뛰기", ">다음<");
    }

    @Test
    void 건너뛰기와_시작하기는_남은_안내를_모두_끈다() throws Exception {
        open("/archive");
        press("/guide/skip", "ARCHIVE", "/archive");
        for (String url : new String[] {"/", "/archive", "/notifications", "/settings"}) {
            assertThat(open(url)).doesNotContain(GUIDE);
        }

        cookie = null;
        open("/settings");
        press("/guide/finish", "SETTINGS", "/");
        assertThat(open("/")).doesNotContain(GUIDE);
    }

    @Test
    void 가입한_지_7일이_지나면_보여주지_않고_다시_보기는_보여준다() throws Exception {
        entityManager.createNativeQuery("update users set created_at = date_sub(created_at, interval 8 day)")
                .executeUpdate();
        entityManager.clear();
        assertThat(open("/")).doesNotContain(GUIDE);
        assertThat(open("/settings")).doesNotContain(GUIDE).contains("안내 다시 보기");

        send(post("/guide/replay"), "/");
        assertThat(open("/")).contains("guide-title\">홈</h2>");
        press("/guide/next", "HOME", "/");
        assertThat(open("/")).contains("끌어올려 보기");
        assertThat(open("/")).doesNotContain(GUIDE);
    }

    @Test
    void 다른_계정의_안내_기록은_쓰지_않는다() throws Exception {
        open("/");
        userService.signUp("second@example.com", "password1");
        me = userDetailsService.loadUserByUsername("second@example.com");

        assertThat(open("/")).contains(GUIDE);
    }

    @Test
    void 가입_직후_안내는_홈으로_보내고_설정의_안내는_설정으로_보낸다() throws Exception {
        mockMvc.perform(get("/welcome")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/welcome").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("홈 화면에 아이콘")))
                .andExpect(content().string(containsString("href=\"/\">안내를 확인했어요")))
                .andExpect(content().string(not(containsString("‹ 설정"))));
        assertThat(open("/settings/home-screen")).contains("href=\"/settings\">안내를 확인했어요", "‹ 설정");
    }

    /** 브라우저처럼 안내 쿠키를 이어서 보낸다. */
    private String open(String url) throws Exception {
        MvcResult result = perform(get(url));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    private void press(String url, String tab, String redirect) throws Exception {
        send(post(url).param("tab", tab), redirect);
    }

    private void send(MockHttpServletRequestBuilder request, String redirect) throws Exception {
        assertThat(perform(request.with(csrf())).getResponse().getRedirectedUrl()).isEqualTo(redirect);
    }

    private MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
        if (cookie != null) {
            request.cookie(cookie);
        }
        MvcResult result = mockMvc.perform(request.with(user(me))).andReturn();
        for (Cookie set : result.getResponse().getCookies()) {
            if (set.getName().startsWith("chakchak-guide-")) {
                cookie = set;
            }
        }
        return result;
    }
}
