package com.chakchak.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.authentication.rememberme.CookieTheftException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 자동 로그인 토큰이 맞지 않으면 오류 화면 대신 로그인 화면으로 보낸다. 이 예외만 처리한다.
 * 토큰 삭제와 쿠키 만료는 예외를 던지기 전에 자동 로그인 서비스가 한다.
 * 자동 로그인 필터보다 앞에 둔다.
 */
@Slf4j
public class CookieTheftRedirectFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (CookieTheftException e) {
            // 토큰 값과 사용자 정보는 남기지 않는다.
            log.warn("자동 로그인 토큰이 맞지 않아 해당 사용자의 자동 로그인을 모두 해제했습니다.");
            response.sendRedirect(request.getContextPath() + "/login?relogin");
        }
    }
}
