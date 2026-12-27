package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.chakchak.analysis.AiCallBudget;
import com.chakchak.analysis.AiClassifier;
import com.chakchak.analysis.AiGateway;
import com.chakchak.analysis.OcrService;
import com.chakchak.push.PushSender;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.security.LoginUserDetailsService;
import com.chakchak.security.SignupLimiter;
import com.chakchak.service.AnalysisDispatcher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * 통합 테스트의 공통 설정. 모든 테스트가 컨텍스트 하나를 함께 써야 create-drop이 한 번만 실행된다.
 * spy는 실패 상황을 만들 때만 동작을 바꾸며, 테스트마다 초기화된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
abstract class IntegrationTest {

    /** 구글과 통신하는 세 곳만 가짜다. state, nonce 확인과 그 뒤의 처리는 실제 코드가 한다. */
    @MockitoBean
    RestClientAuthorizationCodeTokenResponseClient googleTokenClient;

    @MockitoBean
    JwtDecoderFactory<ClientRegistration> googleDecoderFactory;

    @MockitoBean
    OidcUserService googleUserService;

    @Autowired
    private MockMvc googleBrowser;

    @MockitoSpyBean
    LoginUserDetailsService userDetailsService;

    @MockitoSpyBean
    SecurityContextRepository securityContextRepository;

    @MockitoSpyBean
    ScreenshotRepository screenshotRepository;

    /** 분석은 외부 호출 없이 시험한다. OCR·AI·처리 시작은 가짜이고, 필요한 시험이 응답을 정한다. */
    @MockitoBean
    AnalysisDispatcher analysisDispatcher;

    @MockitoBean
    OcrService ocrService;

    @MockitoBean
    AiClassifier aiClassifier;

    /** 외부 푸시 서비스로 보내지 않는다. */
    @MockitoBean
    PushSender pushSender;

    /** 실제처럼 동작하고, 한도 시험에서만 값을 바꾼다. */
    @MockitoSpyBean
    AiGateway aiGateway;

    @MockitoSpyBean
    AiCallBudget aiCallBudget;

    @Autowired
    SignupLimiter signupLimiter;

    /** 시험들이 같은 IP를 쓰므로 시도 횟수 기록을 매번 비운다. */
    @BeforeEach
    void resetAttemptLimits() {
        signupLimiter.clear();
    }

    /** 시험에서 이 이메일의 구글 계정 번호 */
    static String sub(String email) {
        return "sub-" + email.strip().toLowerCase(java.util.Locale.ROOT);
    }

    /** '자동 로그인'을 고르고 구글 버튼을 누른 뒤 그 이메일의 구글 계정으로 돌아온다. */
    MvcResult googleSignIn(String email, boolean remember, MockHttpSession session, Cookie... cookies)
            throws Exception {
        MockHttpServletRequestBuilder start = post("/auth/google").with(csrf()).session(session);
        if (remember) {
            start.param("remember-me", "on");
        }
        if (cookies.length > 0) {
            start.cookie(cookies);
        }
        MvcResult started = googleBrowser.perform(start).andReturn();
        MockHttpSession current = (MockHttpSession) started.getRequest().getSession(false);
        return returnFromGoogle(sub(email), email, current, cookies);
    }

    /** 처음 온 사람이 구글에서 돌아와 동의하고 가입한다. */
    MvcResult googleSignUp(String email, boolean remember, Cookie... cookies) throws Exception {
        MvcResult back = googleSignIn(email, remember, new MockHttpSession(), cookies);
        assertThat(back.getResponse().getRedirectedUrl()).isEqualTo("/join");
        MockHttpServletRequestBuilder join = post("/join").with(csrf()).with(withValidSessionCookie())
                .param("storageAgreed", "true").session((MockHttpSession) back.getRequest().getSession(false));
        MvcResult joined = googleBrowser.perform(join).andReturn();
        // 브라우저에는 구글에서 돌아올 때 받은 쿠키 지시도 남아 있다.
        for (Cookie cookie : back.getResponse().getCookies()) {
            if (joined.getResponse().getCookie(cookie.getName()) == null) {
                joined.getResponse().addCookie(cookie);
            }
        }
        return joined;
    }

    /** 가짜 요청은 세션 쿠키가 없어, 실제 브라우저처럼 유효한 세션 ID를 보낸 것으로 표시한다. */
    static RequestPostProcessor withValidSessionCookie() {
        return request -> {
            request.setRequestedSessionIdValid(true);
            return request;
        };
    }

    /** 구글 화면으로 보내진 세션이 그 구글 계정으로 돌아온다. */
    MvcResult returnFromGoogle(String googleSub, String email, MockHttpSession session, Cookie... cookies)
            throws Exception {
        Map<String, String> query = authorizationQuery(session);
        fakeGoogle(googleSub, email, true, query.get("nonce"));
        return callback(session, query.get("state"), cookies);
    }

    MvcResult callback(MockHttpSession session, String state, Cookie... cookies) throws Exception {
        MockHttpServletRequestBuilder back = get("/login/oauth2/code/google").session(session)
                .with(withValidSessionCookie()).param("code", "code").param("state", state);
        if (cookies.length > 0) {
            back.cookie(cookies);
        }
        return googleBrowser.perform(back).andReturn();
    }

    Map<String, String> authorizationQuery(MockHttpSession session) throws Exception {
        String location = googleBrowser.perform(get("/oauth2/authorization/google").session(session))
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).startsWith("https://accounts.google.com/");
        return UriComponentsBuilder.fromUriString(location).build().getQueryParams().toSingleValueMap()
                .entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                        e -> URLDecoder.decode(e.getValue(), StandardCharsets.UTF_8)));
    }

    void fakeGoogle(String googleSub, String email, boolean verified, String nonce) {
        when(googleTokenClient.getTokenResponse(any())).thenReturn(OAuth2AccessTokenResponse.withToken("access")
                .tokenType(OAuth2AccessToken.TokenType.BEARER).expiresIn(60).scopes(Set.of("openid"))
                .additionalParameters(Map.of("id_token", "id-token")).build());
        Jwt idToken = Jwt.withTokenValue("id-token").header("alg", "RS256")
                .issuer("https://accounts.google.com").subject(googleSub).audience(List.of("test-client"))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .claim("nonce", nonce).claim("email", email).claim("email_verified", verified)
                .build();
        when(googleDecoderFactory.createDecoder(any())).thenReturn(token -> idToken);
        when(googleUserService.loadUser(any())).thenReturn(new DefaultOidcUser(List.of(),
                new OidcIdToken("id-token", idToken.getIssuedAt(), idToken.getExpiresAt(), idToken.getClaims())));
    }
}
