package com.chakchak.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.chakchak.repository.UserRepository;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 탈퇴한 계정의 세션으로 온 요청은 로그아웃시키고 로그인 화면으로 보낸다.
 * 계정 행이 없는 세션(DB를 새로 만들거나 되돌린 경우)은 화면을 열 때 확인해 500 대신 로그인 화면으로 보낸다.
 */
@RequiredArgsConstructor
public class DeletedAccountFilter extends OncePerRequestFilter {

    private final DeletedAccounts deletedAccounts;
    private final UserRepository userRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser user
                && deletedAccounts.contains(user)) {
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            response.sendRedirect(request.getContextPath() + "/login?withdrawn");
            return;
        }
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser user
                && opensPage(request) && !userRepository.existsById(user.getId())) {
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            response.sendRedirect(request.getContextPath() + "/login");
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean opensPage(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return "GET".equals(request.getMethod()) && accept != null && accept.contains("text/html");
    }
}
