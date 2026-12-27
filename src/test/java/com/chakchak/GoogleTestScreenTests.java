package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;

import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

/** 구글 로그인 0단계 시험 화면. 구글의 응답은 가짜다. */
@TestPropertySource(properties = {"app.google.client-id=test-client", "app.google.client-secret=test-secret"})
class GoogleTestScreenTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @MockitoBean RestClientAuthorizationCodeTokenResponseClient tokenClient;
    @MockitoBean JwtDecoderFactory<ClientRegistration> decoderFactory;
    /** 실제 구글의 사용자 정보 주소를 부르지 않는다. */
    @MockitoBean OidcUserService userService;

    @Test
    void 로그인하지_않아도_열리고_구글_주소로_보낸다() throws Exception {
        mockMvc.perform(get("/google-test")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Google로 시험하기")));
        mockMvc.perform(get("/google-test.webmanifest")).andExpect(status().isOk());

        Map<String, String> query = authorizationQuery(new MockHttpSession());

        assertThat(query.get("redirect_uri")).endsWith("/login/oauth2/code/google");
        assertThat(query.get("scope")).contains("openid").contains("email").doesNotContain("profile");
        assertThat(query).containsKeys("state", "nonce", "code_challenge");
        assertThat(query.get("prompt")).isEqualTo("select_account");
    }

    @Test
    void 돌아오면_결과와_세션_유지를_보여주고_계정과_로그인은_만들지_않는다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/google-test/start").session(session).with(csrf()))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
        Map<String, String> query = authorizationQuery(session);
        fakeGoogle(query.get("nonce"));

        mockMvc.perform(get("/login/oauth2/code/google").session(session)
                        .param("code", "code").param("state", query.get("state")))
                .andExpect(redirectedUrl("/google-test"));

        mockMvc.perform(get("/google-test").session(session))
                .andExpect(content().string(containsString("te***@example.com")))
                .andExpect(content().string(containsString("유지됨")));
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
        assertThat(userRepository.count()).isZero();
        // 다른 화면은 여전히 로그인이 필요하다.
        mockMvc.perform(get("/archive").session(session)).andExpect(status().is3xxRedirection());
    }

    @Test
    void 세션을_잃고_돌아오면_실패로_보여준다() throws Exception {
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(get("/login/oauth2/code/google").session(session).param("code", "c").param("state", "s"))
                .andExpect(redirectedUrl("/google-test"));

        mockMvc.perform(get("/google-test").session(session))
                .andExpect(content().string(containsString("authorization_request_not_found")))
                .andExpect(content().string(containsString("끊김")));
    }

    @Test
    void 로그인한_사람은_시험해도_로그인이_그대로다() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Object context = new Object();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        mockMvc.perform(post("/google-test/start").session(session).with(csrf())
                .with(user(new LoginUser(1L, "me@example.com", "x"))));
        Map<String, String> query = authorizationQuery(session);
        fakeGoogle(query.get("nonce"));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

        mockMvc.perform(get("/login/oauth2/code/google").session(session)
                .param("code", "code").param("state", query.get("state")));

        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
                .isSameAs(context);
    }

    private Map<String, String> authorizationQuery(MockHttpSession session) throws Exception {
        String location = mockMvc.perform(get("/oauth2/authorization/google").session(session))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).startsWith("https://accounts.google.com/");
        return UriComponentsBuilder.fromUriString(location).build().getQueryParams().toSingleValueMap()
                .entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,
                        e -> java.net.URLDecoder.decode(e.getValue(), java.nio.charset.StandardCharsets.UTF_8)));
    }

    private void fakeGoogle(String nonce) {
        when(tokenClient.getTokenResponse(any())).thenReturn(OAuth2AccessTokenResponse.withToken("access")
                .tokenType(OAuth2AccessToken.TokenType.BEARER).expiresIn(60)
                .scopes(java.util.Set.of("openid"))
                .additionalParameters(Map.of("id_token", "id-token")).build());
        Jwt idToken = Jwt.withTokenValue("id-token").header("alg", "RS256")
                .issuer("https://accounts.google.com").subject("google-sub")
                .audience(java.util.List.of("test-client"))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .claim("nonce", nonce).claim("email", "tester@example.com").claim("email_verified", true)
                .build();
        when(decoderFactory.createDecoder(any())).thenReturn(token -> idToken);
        when(userService.loadUser(any())).thenReturn(new DefaultOidcUser(java.util.List.of(),
                new OidcIdToken("id-token", idToken.getIssuedAt(), idToken.getExpiresAt(), idToken.getClaims())));
    }
}
