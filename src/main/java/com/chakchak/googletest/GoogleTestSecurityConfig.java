package com.chakchak.googletest;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/**
 * 시험 화면만의 필터 체인. 구글 인증 결과를 세션에 저장하지 않아 퍼키의 로그인 상태가 생기거나 바뀌지 않는다.
 * 구글 토큰도 보관하지 않는다.
 */
@Configuration
@Conditional(GoogleKeysPresent.class)
class GoogleTestSecurityConfig {

    static final String PAGE = "/google-test";

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(@Value("${app.google.client-id}") String clientId,
                                                              @Value("${app.google.client-secret}") String secret) {
        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId)
                .clientSecret(secret)
                // 이름과 사진은 받지 않는다.
                .scope("openid", "email")
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .build());
    }

    @Bean
    @Order(1)
    SecurityFilterChain googleTestFilterChain(HttpSecurity http, ClientRegistrationRepository registrations,
                                              CsrfTokenRepository csrfTokenRepository) {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        // 계정이 여러 개일 때를 볼 수 있게 항상 고르게 한다.
        resolver.setAuthorizationRequestCustomizer(
                request -> request.additionalParameters(params -> params.put("prompt", "select_account")));
        return http
                .securityMatcher(PAGE, PAGE + "/**", PAGE + ".webmanifest", "/oauth2/authorization/google", "/login/oauth2/code/google")
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context
                        .securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.none()))
                .requestCache(cache -> cache.disable())
                .oauth2Login(login -> login
                        .loginPage(PAGE)
                        .loginProcessingUrl("/login/oauth2/code/google")
                        .authorizedClientRepository(new NoTokenStorage())
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver))
                        .successHandler((request, response, authentication) -> finish(request, response,
                                success((OidcUser) authentication.getPrincipal())))
                        .failureHandler((request, response, exception) -> finish(request, response,
                                new String[] {null, exception instanceof OAuth2AuthenticationException oauth
                                        ? oauth.getError().getErrorCode() : "unknown"})))
                .build();
    }

    /** {가린 이메일, null} */
    private static String[] success(OidcUser user) {
        return Boolean.TRUE.equals(user.getEmailVerified())
                ? new String[] {mask(user.getEmail()), null}
                : new String[] {null, "email_not_verified"};
    }

    private static void finish(HttpServletRequest request, HttpServletResponse response, String[] outcome)
            throws IOException {
        HttpSession session = request.getSession();
        boolean success = outcome[0] != null;
        session.setAttribute(GoogleTestResult.SESSION_KEY, new GoogleTestResult(success,
                session.getAttribute(GoogleTestResult.MARKER_KEY) != null, success ? outcome[0] : outcome[1]));
        response.sendRedirect(request.getContextPath() + PAGE);
    }

    static String mask(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        return at < 1 ? "(이메일 없음)" : email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }

    private static final class NoTokenStorage implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String id,
                org.springframework.security.core.Authentication principal, HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client,
                org.springframework.security.core.Authentication principal, HttpServletRequest request,
                HttpServletResponse response) {
        }

        @Override
        public void removeAuthorizedClient(String id, org.springframework.security.core.Authentication principal,
                HttpServletRequest request, HttpServletResponse response) {
        }
    }
}
