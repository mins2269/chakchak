package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.chakchak.service.UserService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.DigestUtils;

/** 정적 파일은 내용의 해시가 붙은 주소로 쓰고 오래 보관한다. 화면은 보관하지 않는다. */
class StaticCacheTests extends IntegrationTest {

    private static final String LONG = "max-age=31536000, private, immutable";
    private static final Pattern STATIC = Pattern.compile("(?:href|src)=\"(/(?:css|js|icons)/[^\"]+)\"");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;

    @Test
    void 화면의_정적_파일_주소는_지금_내용의_해시이고_오래_보관한다() throws Exception {
        UserDetails me = signUp();
        for (String page : new String[] {"/", "/search", "/settings", "/settings/notifications", "/archive"}) {
            List<String> urls = staticUrls(fetch(get(page).with(user(me))).getContentAsString());
            assertThat(urls).isNotEmpty();
            for (String url : urls) {
                MockHttpServletResponse response = fetch(get(url).with(user(me)));
                assertThat(response.getStatus()).as(url).isEqualTo(200);
                assertThat(response.getHeader("Cache-Control")).as(url).isEqualTo(LONG);
                assertThat(response.getHeader("Pragma")).as(url).isNull();
                Matcher name = Pattern.compile("(.+)-([0-9a-f]{32})(\\.\\w+)").matcher(url);
                assertThat(name.matches()).as(url).isTrue();
                byte[] file = new ClassPathResource("static" + name.group(1) + name.group(3)).getContentAsByteArray();
                assertThat(response.getContentAsByteArray()).as(url).isEqualTo(file);
                assertThat(name.group(2)).as(url).isEqualTo(DigestUtils.md5DigestAsHex(file));
            }
        }
    }

    @Test
    void 화면과_해시_없는_주소와_옛_해시는_보관하지_않는다() throws Exception {
        UserDetails me = signUp();
        for (String url : new String[] {"/login", "/signup", "/privacy"}) {
            assertNoStore(fetch(get(url)));
        }
        for (String url : new String[] {"/", "/search", "/settings", "/archive", "/notifications"}) {
            assertNoStore(fetch(get(url).with(user(me))));
        }
        for (String url : new String[] {"/css/base.css", "/icons/icon-192-v4.png", "/manifest.json", "/sw.js"}) {
            MockHttpServletResponse response = fetch(get(url));
            assertThat(response.getStatus()).as(url).isEqualTo(200);
            assertNoStore(response);
        }
        MockHttpServletResponse stale = fetch(get("/css/base-" + "0".repeat(32) + ".css"));
        assertThat(stale.getStatus()).isEqualTo(404);
        assertThat(String.valueOf(stale.getHeader("Cache-Control"))).doesNotContain("immutable");
        String login = fetch(get("/login")).getContentAsString(StandardCharsets.UTF_8);
        assertThat(login).contains("href=\"/manifest.json\"");
    }

    @Test
    void 로그인하지_않아도_스크립트를_받고_해시_주소는_보관한다() throws Exception {
        UserDetails me = signUp();
        String script = staticUrls(fetch(get("/").with(user(me))).getContentAsString()).stream()
                .filter(url -> url.startsWith("/js/")).findFirst().orElseThrow();

        MockHttpServletResponse response = fetch(get(script));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Cache-Control")).contains("immutable");
    }

    private static void assertNoStore(MockHttpServletResponse response) {
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
    }

    private static List<String> staticUrls(String html) {
        return STATIC.matcher(html).results().map(found -> found.group(1)).distinct().toList();
    }

    private MockHttpServletResponse fetch(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private UserDetails signUp() {
        userService.signUp("sub-" + "static@example.com", "static@example.com");
        return userDetailsService.loadUserByUsername("static@example.com");
    }
}
