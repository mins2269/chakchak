package com.chakchak.config;

import com.chakchak.security.CookieTheftRedirectFilter;
import com.chakchak.security.DeviceRememberMeServices;
import com.chakchak.security.LoginTokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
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

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            DeviceRememberMeServices rememberMeServices,
                                            CsrfTokenRepository csrfTokenRepository,
                                            SecurityContextRepository securityContextRepository) {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/signup", "/login", "/error").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("email")
                        .defaultSuccessUrl("/", true)
                        .permitAll())
                .rememberMe(remember -> remember
                        .key(rememberMeKey)
                        .rememberMeServices(rememberMeServices))
                // 토큰이 맞지 않을 때 500 대신 로그인 화면으로 보낸다.
                .addFilterBefore(new CookieTheftRedirectFilter(), RememberMeAuthenticationFilter.class)
                // 로그아웃하면 rememberMeServices가 이 사용자의 토큰을 모두 지운다.
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) {
        return configuration.getAuthenticationManager();
    }

    @Bean
    LoginTokenRepository loginTokenRepository(DataSource dataSource) {
        LoginTokenRepository repository = new LoginTokenRepository();
        repository.setDataSource(dataSource);
        return repository;
    }

    @Bean
    DeviceRememberMeServices rememberMeServices(UserDetailsService userDetailsService,
                                                LoginTokenRepository tokenRepository) {
        DeviceRememberMeServices services =
                new DeviceRememberMeServices(rememberMeKey, userDetailsService, tokenRepository, Clock.systemUTC());
        services.setTokenValiditySeconds((int) REMEMBER_ME_VALIDITY.toSeconds());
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
