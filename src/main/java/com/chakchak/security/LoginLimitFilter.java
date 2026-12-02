package com.chakchak.security;

import com.chakchak.domain.User;
import com.chakchak.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 로그인 요청을 {@link LoginAttemptLimiter}로 제한한다. 로그인 필터보다 앞에 두고,
 * 결과는 {@link #successHandler}와 {@link #failureHandler}로 받는다.
 * IP는 {@code getRemoteAddr()}이다. 프록시 뒤에서는 서버 설정이 믿는 프록시의 전달 헤더로 바꿔 둔다.
 */
@Slf4j
@RequiredArgsConstructor
public class LoginLimitFilter extends OncePerRequestFilter {

    private static final String RESULT = LoginLimitFilter.class.getName() + ".result";

    private final LoginAttemptLimiter limiter;
    private final UserRepository userRepository;
    private final RequestMatcher loginRequest =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/login");

    private enum Result { SUCCEEDED, WRONG_CREDENTIALS }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !loginRequest.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String email = accountKey(request.getParameter("email"));
        String ip = request.getRemoteAddr();
        if (!limiter.tryStart(email, ip)) {
            response.sendRedirect(request.getContextPath() + "/login?blocked");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            record(request.getAttribute(RESULT), email, ip);
        }
    }

    private void record(Object result, String email, String ip) {
        if (result == Result.SUCCEEDED) {
            limiter.succeeded(email, ip);
        } else if (result == Result.WRONG_CREDENTIALS) {
            if (limiter.failed(email, ip)) {
                // 이메일은 남기지 않는다.
                log.warn("로그인 실패가 반복돼 {}분 동안 막습니다. ip={}",
                        LoginAttemptLimiter.BLOCK_TIME.toMinutes(), ip);
            }
        } else {
            limiter.cancelled(email, ip);
        }
    }

    /**
     * DB는 악센트만 다른 이메일도 같은 계정으로 찾는다. 표기를 바꿔 한도를 피하지 못하도록
     * 가입한 계정이면 저장된 이메일로 센다.
     */
    private String accountKey(String input) {
        // 로그인 필터가 앞뒤를 trim 한 값으로 인증한다.
        String email = User.normalizeEmail(input == null ? "" : input.trim());
        if (email.length() > User.EMAIL_MAX_LENGTH) {
            return email.substring(0, User.EMAIL_MAX_LENGTH);
        }
        return userRepository.findByEmail(email).map(User::getEmail).orElse(email);
    }

    public static AuthenticationSuccessHandler successHandler(String targetUrl) {
        SimpleUrlAuthenticationSuccessHandler redirect = new SimpleUrlAuthenticationSuccessHandler(targetUrl);
        redirect.setAlwaysUseDefaultTargetUrl(true);
        return (request, response, authentication) -> {
            request.setAttribute(RESULT, Result.SUCCEEDED);
            redirect.onAuthenticationSuccess(request, response, authentication);
        };
    }

    public static AuthenticationFailureHandler failureHandler(String failureUrl) {
        SimpleUrlAuthenticationFailureHandler redirect = new SimpleUrlAuthenticationFailureHandler(failureUrl);
        return (request, response, exception) -> {
            if (exception instanceof BadCredentialsException) {
                request.setAttribute(RESULT, Result.WRONG_CREDENTIALS);
            }
            redirect.onAuthenticationFailure(request, response, exception);
        };
    }
}
