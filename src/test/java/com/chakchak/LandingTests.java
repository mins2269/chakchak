package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 로그인하지 않은 사람의 첫 화면 */
class LandingTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;

    @Test
    void 로그인하지_않으면_세션을_만들지_않고_첫_화면을_보여준다() throws Exception {
        MvcResult result = mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn();
        String page = result.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(page)
                .contains("href=\"#cta\"", "id=\"cta\"", "href=\"#intro\"", "id=\"intro\"")
                .contains("이미 계정이 있어요", "href=\"/login\"", "href=\"/signup\"",
                        "href=\"/privacy?from=landing\"", "href=\"/terms?from=landing\"")
                .contains("폴더, 태그, 메모로 바로 찾아요", "홈 화면에 추가하면")
                .contains("AI가 폴더를 제안하고, 확인만 하면 끝나요", "AI에 보내요. <span class=\"keep\">다만 완벽하지는 않아요.</span>")
                .contains("<b>쿠폰 만료 3일 전이에요 (12/08)</b>").doesNotContain("폴더로 나누", "12/8에 만료")
                .contains("/js/standalone", "/js/landing", "/css/landing")
                .doesNotContain("무료", "링크", "사진 속 글자", "class=\"tabbar\"", "_csrf");
        assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void 로그인했거나_자동_로그인이면_홈이다() throws Exception {
        userService.signUp("landing@example.com", "password1");
        LoginUser me = (LoginUser) userDetailsService.loadUserByUsername("landing@example.com");
        Cookie remember = mockMvc.perform(post("/login").with(csrf()).param("email", "landing@example.com")
                        .param("password", "password1").param("remember-me", "on"))
                .andExpect(redirectedUrl("/"))
                .andReturn().getResponse().getCookie("remember-me");

        for (var request : new org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder[] {
                get("/").with(user(me)), get("/").cookie(remember)}) {
            assertThat(mockMvc.perform(request).andExpect(status().isOk()).andReturn()
                    .getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .contains("class=\"tabbar\"").doesNotContain("id=\"cta\"");
        }
    }

    @Test
    void 첫_화면_말고는_여전히_로그인이_필요하다() throws Exception {
        for (String url : new String[] {"/archive", "/notifications", "/settings", "/search", "/sort"}) {
            mockMvc.perform(get(url)).andExpect(redirectedUrl("/login"));
        }
        mockMvc.perform(post("/").with(csrf())).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 방침과_약관은_첫_화면에서_열면_처음으로_가입에서_열면_회원가입으로_돌아간다() throws Exception {
        userService.signUp("policy@example.com", "password1");
        LoginUser me = (LoginUser) userDetailsService.loadUserByUsername("policy@example.com");
        for (String url : new String[] {"/privacy", "/terms"}) {
            assertThat(page(get(url).param("from", "landing")))
                    .contains("href=\"/\" aria-label=\"처음으로\"").doesNotContain("회원가입으로");
            assertThat(page(get(url))).contains("href=\"/signup\" aria-label=\"회원가입으로\"");
            assertThat(page(get(url).param("from", "elsewhere"))).contains("aria-label=\"회원가입으로\"");
            assertThat(page(get(url).param("from", "landing").with(user(me))))
                    .contains("href=\"/settings\" aria-label=\"설정으로\"");
        }
    }

    private String page(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void 첫_화면의_파일은_로그인_없이_받는다() throws Exception {
        for (String url : new String[] {"/js/standalone.js", "/js/landing.js", "/css/landing.css"}) {
            mockMvc.perform(get(url)).andExpect(status().isOk());
        }
    }
}
