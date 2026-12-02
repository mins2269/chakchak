package com.chakchak.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** 가입 요청을 {@link SignupLimiter}로 제한한다. 막힌 요청은 비밀번호 해시를 만들기 전에 돌려보낸다. */
@Slf4j
@RequiredArgsConstructor
public class SignupLimitFilter extends OncePerRequestFilter {

    private final SignupLimiter limiter;
    private final RequestMatcher signupRequest =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/signup");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !signupRequest.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = request.getRemoteAddr();
        if (!limiter.tryAcquire(ip)) {
            log.warn("가입 요청이 많아 막았습니다. ip={}", ip);
            response.sendRedirect(request.getContextPath() + "/signup?blocked");
            return;
        }
        chain.doFilter(request, response);
    }
}
