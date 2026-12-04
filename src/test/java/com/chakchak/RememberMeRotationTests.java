package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.security.DeviceRememberMeServices;
import com.chakchak.security.LoginTokenRepository;
import jakarta.servlet.http.Cookie;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.rememberme.CookieTheftException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/** 같은 자동 로그인 쿠키가 거의 동시에 여러 번 오는 경우 */
@ExtendWith(OutputCaptureExtension.class)
class RememberMeRotationTests extends IntegrationTest {

    private static final String COOKIE = "remember-me";
    private static final String EMAIL = "rotate@example.com";

    @Autowired MockMvc mockMvc;
    @Autowired LoginTokenRepository tokenRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    final MutableClock clock = new MutableClock();
    DeviceRememberMeServices services;
    Cookie original;

    @BeforeEach
    void setUp() throws Exception {
        original = mockMvc.perform(post("/signup")
                        .param("email", EMAIL).param("password", "password1")
                        .param("storageAgreed", "true").param(COOKIE, "on").with(csrf()))
                .andReturn().getResponse().getCookie(COOKIE);
        // 다른 기기
        mockMvc.perform(post("/login").param("email", EMAIL).param("password", "password1")
                .param(COOKIE, "on").with(csrf()));
        services = new DeviceRememberMeServices("test", userDetailsService, tokenRepository, clock);
        services.setTokenValiditySeconds((int) Duration.ofDays(30).toSeconds());
    }

    @Test
    void 바꾼_직후에는_이전_토큰도_인정하고_새로_바꾸지_않는다() {
        Result first = autoLogin(original);
        String storedAfterFirst = storedTokens();
        clock.advance(Duration.ofSeconds(9));

        Result second = autoLogin(original);

        assertThat(first.cookie()).isNotNull();
        assertThat(second.authentication().getName()).isEqualTo(EMAIL);
        assertThat(second.cookie()).isNull();
        assertThat(storedTokens()).isEqualTo(storedAfterFirst);
        // 첫 응답의 새 쿠키는 계속 쓸 수 있다.
        assertThat(autoLogin(first.cookie()).authentication()).isNotNull();
        assertThat(tokenCount()).isEqualTo(2);
    }

    @Test
    void 십_초가_지난_이전_토큰은_도난으로_보고_모두_지운다() {
        autoLogin(original);
        clock.advance(Duration.ofSeconds(10));

        assertThatThrownBy(() -> autoLogin(original)).isInstanceOf(CookieTheftException.class);

        assertThat(tokenCount()).isZero();
    }

    @Test
    void 두_번_전의_토큰은_바로_도난으로_본다() {
        Result first = autoLogin(original);
        autoLogin(first.cookie());

        assertThatThrownBy(() -> autoLogin(original)).isInstanceOf(CookieTheftException.class);
    }

    @Test
    void 로그아웃하면_방금_바꾼_이전_토큰도_쓸_수_없다() {
        autoLogin(original);
        tokenRepository.removeUserTokens(EMAIL);

        assertThat(autoLogin(original).authentication()).isNull();
    }

    @Test
    void 같은_쿠키만_보낸_두_번째_요청도_로그인한다() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/archive").cookie(original))
                    .andExpect(status().isOk())
                    .andExpect(authenticated().withUsername(EMAIL));
        }
        assertThat(tokenCount()).isEqualTo(2);
    }

    @Test
    void 토큰이_맞지_않으면_로그인_화면으로_보내_안내하고_모두_지운다() throws Exception {
        // 두 번 바꿔 처음 쿠키를 확실히 옛것으로 만든다.
        Cookie second = mockMvc.perform(get("/archive").cookie(original)).andReturn().getResponse().getCookie(COOKIE);
        mockMvc.perform(get("/archive").cookie(second)).andExpect(status().isOk());

        MockHttpServletResponse response = mockMvc.perform(get("/archive").cookie(original))
                .andExpect(redirectedUrl("/login?relogin"))
                .andExpect(unauthenticated())
                .andReturn().getResponse();

        assertThat(response.getCookie(COOKIE).getMaxAge()).isZero();
        assertThat(tokenCount()).isZero();
        mockMvc.perform(get("/login").param("relogin", ""))
                .andExpect(content().string(containsString("다시 로그인해 주세요.")));
        mockMvc.perform(get("/login"))
                .andExpect(content().string(not(containsString("다시 로그인해 주세요."))));
    }

    @Test
    void 다른_오류는_로그인_화면으로_숨기지_않는다() {
        doThrow(new IllegalStateException("조회 실패")).when(userDetailsService).loadUserByUsername(EMAIL);

        assertThatThrownBy(() -> mockMvc.perform(get("/archive").cookie(original)))
                .hasStackTraceContaining("조회 실패");
    }

    @Test
    void 마지막_사용에서_30일이_지나면_자동_로그인하지_않는다() throws Exception {
        lastUsed(Duration.ofDays(31));

        mockMvc.perform(get("/archive").cookie(original))
                .andExpect(redirectedUrl("/login"))
                .andExpect(unauthenticated());
    }

    @Test
    void 삼십_일_안에_쓰면_로그인하고_그때부터_다시_30일이다() throws Exception {
        lastUsed(Duration.ofDays(29));

        Cookie renewed = mockMvc.perform(get("/archive").cookie(original))
                .andExpect(authenticated().withUsername(EMAIL))
                .andReturn().getResponse().getCookie(COOKIE);

        assertThat(renewed.getMaxAge()).isEqualTo((int) Duration.ofDays(30).toSeconds());
        // 두 기기 중 방금 쓴 쪽의 마지막 사용 시각이 지금으로 바뀐다.
        assertThat(jdbcTemplate.queryForObject("select max(last_used) from persistent_logins", Timestamp.class)
                .toInstant()).isAfter(Instant.now().minus(Duration.ofMinutes(1)));
    }

    @Test
    void 만료된_교체_기록은_다음_교체_때_지운다() {
        Result first = autoLogin(original);
        clock.advance(Duration.ofSeconds(60));
        // 시간이 지난 것만으로는 지우지 않는다.
        assertThat(rotations()).hasSize(1);
        Object expired = rotations().values().iterator().next();

        autoLogin(first.cookie());

        assertThat(rotations()).hasSize(1).doesNotContainValue(expired);
    }

    @Test
    void 토큰_값을_로그에_남기지_않는다(CapturedOutput output) throws Exception {
        List<String> secrets = new ArrayList<>(secretsOf(original));
        Cookie second = mockMvc.perform(get("/archive").cookie(original)).andReturn().getResponse().getCookie(COOKIE);
        secrets.addAll(secretsOf(second));
        Cookie third = mockMvc.perform(get("/archive").cookie(second)).andReturn().getResponse().getCookie(COOKIE);
        secrets.addAll(secretsOf(third));

        mockMvc.perform(get("/archive").cookie(original)).andExpect(redirectedUrl("/login?relogin"));

        assertThat(output.getAll()).contains("자동 로그인을 모두 해제했습니다.")
                .doesNotContain(secrets);
    }

    /** 쿠키 값과 그 안의 series, token */
    private List<String> secretsOf(Cookie cookie) {
        String value = cookie.getValue();
        String decoded = new String(Base64.getDecoder().decode(value + "=".repeat((4 - value.length() % 4) % 4)),
                StandardCharsets.UTF_8);
        String[] parts = decoded.split(":");
        return List.of(value, URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
    }

    private void lastUsed(Duration ago) {
        jdbcTemplate.update("update persistent_logins set last_used = ? where username = ?",
                Timestamp.from(Instant.now().minus(ago)), EMAIL);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> rotations() {
        return (Map<String, Object>) ReflectionTestUtils.getField(services, "rotations");
    }

    private Result autoLogin(Cookie cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(cookie);
        MockHttpServletResponse response = new MockHttpServletResponse();
        Authentication authentication = services.autoLogin(request, response);
        Cookie issued = response.getCookie(COOKIE);
        return new Result(authentication, issued == null || issued.getMaxAge() == 0 ? null : issued);
    }

    private int tokenCount() {
        return jdbcTemplate.queryForObject(
                "select count(*) from persistent_logins where username = ?", Integer.class, EMAIL);
    }

    private String storedTokens() {
        return jdbcTemplate.queryForList("select token from persistent_logins order by series", String.class)
                .toString();
    }

    private record Result(Authentication authentication, Cookie cookie) {
    }

    private static class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-12-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
