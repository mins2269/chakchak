package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.chakchak.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 실제 서버(톰캣)에 쿠키를 주고받으며 접속한다. 구글의 응답만 가짜다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GoogleLoginServerTests extends IntegrationTest {

    private static final String EMAIL = "server@example.com";

    @LocalServerPort int port;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    private final CookieManager cookies = new CookieManager();
    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build();

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from category where user_id in (select id from users where email = ?)", EMAIL);
        jdbcTemplate.update("delete from persistent_logins where username = ?", EMAIL);
        jdbcTemplate.update("delete from users where email = ?", EMAIL);
    }

    @Test
    void 동의_전에는_닫혀_있고_로그인하면_세션_ID가_새로_발급된다() throws Exception {
        String login = get("/login").body();
        assertThat(post("/auth/google", "_csrf=" + csrfOf(login)).headers().firstValue("location"))
                .get().asString().endsWith("/oauth2/authorization/google");
        String google = get("/oauth2/authorization/google").headers().firstValue("location").orElseThrow();
        fakeGoogle(sub(EMAIL), EMAIL, true, parameter(google, "nonce"));

        HttpResponse<String> back = get("/login/oauth2/code/google?code=code&state="
                + URLEncoder.encode(parameter(google, "state"), StandardCharsets.UTF_8));

        assertThat(back.headers().firstValue("location")).get().asString().endsWith("/join");
        for (String url : new String[] {"/archive", "/settings", "/notifications", "/welcome", "/search"}) {
            assertThat(get(url).headers().firstValue("location")).as(url).get().asString().endsWith("/login");
        }
        String join = get("/join").body();
        String before = sessionId();

        HttpResponse<String> joined = post("/join", "storageAgreed=true&_csrf=" + csrfOf(join));

        assertThat(joined.headers().firstValue("location")).get().asString().endsWith("/welcome");
        assertThat(sessionId()).isNotEqualTo(before);
        assertThat(get("/archive").statusCode()).isEqualTo(200);
        assertThat(userRepository.existsByEmail(EMAIL)).isTrue();
    }

    private String sessionId() {
        return cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri(path)).header("Accept", "text/html").GET());
    }

    private HttpResponse<String> post(String path, String form) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String csrfOf(String page) {
        Matcher matcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(page);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String parameter(String url, String name) {
        Matcher matcher = Pattern.compile("[?&]" + name + "=([^&]+)").matcher(url);
        assertThat(matcher.find()).isTrue();
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }
}
