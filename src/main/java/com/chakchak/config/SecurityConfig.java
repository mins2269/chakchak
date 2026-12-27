package com.chakchak.config;

import com.chakchak.repository.UserRepository;
import com.chakchak.security.CookieTheftRedirectFilter;
import com.chakchak.security.DeletedAccountFilter;
import com.chakchak.security.DeletedAccounts;
import com.chakchak.security.DeviceRememberMeServices;
import com.chakchak.security.LoginTokenRepository;
import com.chakchak.security.PushLogoutHandler;
import com.chakchak.security.SignupLimitFilter;
import com.chakchak.security.SignupLimiter;
import com.chakchak.service.PushService;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import com.chakchak.security.GoogleLoginHandler;
import com.chakchak.security.GoogleTokenDiscard;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

@Configuration
public class SecurityConfig {

    private static final Duration REMEMBER_ME_VALIDITY = Duration.ofDays(30);

    /**
     * DB 토큰 방식에서 키는 실행 중에 만든 인증 객체를 확인하는 데만 쓰인다.
     * 재시작해도 쿠키는 DB 토큰으로 확인하므로 설정값으로 둘 필요가 없다.
     */
    private final String rememberMeKey = UUID.randomUUID().toString();

    /** 구글에 다녀오는 두 주소 */
    private static final String[] GOOGLE_PATHS = {"/oauth2/authorization/google", "/login/oauth2/code/google"};

    /**
     * 구글 인증만 맡는 체인. state, nonce, PKCE, ID 토큰 확인은 Spring Security가 한다.
     * 인증 결과를 세션에 저장하지 않으므로 이것만으로는 어떤 화면도 열리지 않는다.
     */
    @Bean
    @Order(1)
    SecurityFilterChain googleFilterChain(HttpSecurity http, ClientRegistrationRepository registrations,
                                          CsrfTokenRepository csrfTokenRepository,
                                          GoogleLoginHandler googleLoginHandler) {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        // 기기에 남은 구글 계정으로 바로 넘어가지 않고 항상 고른다.
        resolver.setAuthorizationRequestCustomizer(
                request -> request.additionalParameters(params -> params.put("prompt", "select_account")));
        return http
                .securityMatcher(GOOGLE_PATHS)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context
                        .securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .requestCache(cache -> cache.disable())
                .oauth2Login(login -> login
                        .loginPage("/login")
                        .loginProcessingUrl("/login/oauth2/code/google")
                        .authorizedClientRepository(new GoogleTokenDiscard())
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver))
                        .successHandler(googleLoginHandler)
                        .failureHandler(googleLoginHandler))
                .build();
    }

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(@Value("${app.google.client-id}") String clientId,
                                                              @Value("${app.google.client-secret}") String secret) {
        if (clientId.isBlank() || secret.isBlank()) {
            throw new IllegalStateException("GOOGLE_CLIENT_ID와 GOOGLE_CLIENT_SECRET을 설정해야 합니다. 로그인 방법이 구글뿐입니다.");
        }
        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId)
                .clientSecret(secret)
                // 이름과 사진은 받지 않는다.
                .scope("openid", "email")
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .build());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            DeviceRememberMeServices rememberMeServices,
                                            CsrfTokenRepository csrfTokenRepository,
                                            SecurityContextRepository securityContextRepository,
                                            SignupLimiter signupLimiter,
                                            UserRepository userRepository,
                                            PushService pushService,
                                            DeletedAccounts deletedAccounts) {
        return http
                .authorizeHttpRequests(auth -> auth
                        // /join은 로그인 전의 동의 화면이다. 구글 인증을 마친 세션이 아니면 컨트롤러가 돌려보낸다.
                        .requestMatchers("/login", "/auth/google", "/join", "/signup", "/error", "/privacy", "/terms")
                        .permitAll()
                        // 홈 화면 추가에 필요한 파일. 브라우저가 로그인 정보 없이 읽기도 한다.
                        .requestMatchers("/manifest.json", "/sw.js", "/icons/**", "/css/**", "/js/**").permitAll()
                        // 로그인하지 않으면 첫 화면(랜딩)이다. 읽기만 연다.
                        .requestMatchers(HttpMethod.GET, "/").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")))
                .rememberMe(remember -> remember
                        .key(rememberMeKey)
                        .rememberMeServices(rememberMeServices))
                .addFilterBefore(new SignupLimitFilter(signupLimiter), UsernamePasswordAuthenticationFilter.class)
                // 토큰이 맞지 않을 때 500 대신 로그인 화면으로 보낸다.
                .addFilterBefore(new CookieTheftRedirectFilter(), RememberMeAuthenticationFilter.class)
                // 탈퇴한 계정의 남은 세션을 끊는다.
                .addFilterAfter(new DeletedAccountFilter(deletedAccounts, userRepository),
                        RememberMeAuthenticationFilter.class)
                // 로그아웃하면 rememberMeServices가 이 사용자의 토큰을 모두 지우고, 현재 기기의 푸시 구독을 지운다.
                .logout(logout -> logout
                        .addLogoutHandler(new PushLogoutHandler(pushService))
                        .logoutSuccessUrl("/login?logout")
                        .permitAll())
                .build();
    }

    @Bean
    SignupLimiter signupLimiter() {
        return new SignupLimiter(Clock.systemUTC());
    }

    @Bean
    LoginTokenRepository loginTokenRepository(DataSource dataSource) {
        LoginTokenRepository repository = new LoginTokenRepository();
        repository.setDataSource(dataSource);
        return repository;
    }

    @Bean
    DeviceRememberMeServices rememberMeServices(UserDetailsService userDetailsService,
                                                LoginTokenRepository tokenRepository,
                                                @Value("${app.security.secure-cookies}") boolean secureCookies) {
        DeviceRememberMeServices services =
                new DeviceRememberMeServices(rememberMeKey, userDetailsService, tokenRepository, Clock.systemUTC());
        services.setTokenValiditySeconds((int) REMEMBER_ME_VALIDITY.toSeconds());
        if (secureCookies) {
            // 끄면 요청이 HTTPS일 때만 Secure를 붙인다.
            services.setUseSecureCookie(true);
        }
        return services;
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }

    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokenRepository) {
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(),
                new CsrfAuthenticationStrategy(csrfTokenRepository)));
    }
}
