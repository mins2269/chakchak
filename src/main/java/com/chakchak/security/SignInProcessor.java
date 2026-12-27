package com.chakchak.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/** 가입 직후 로그인. 로그인 화면과 같이 세션 ID·CSRF 토큰 교체와 자동 로그인을 처리한다. */
@Component
@RequiredArgsConstructor
public class SignInProcessor {

    private final UserDetailsService userDetailsService;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final DeviceRememberMeServices rememberMeServices;

    /** 구글 인증이나 가입 동의가 끝난 계정으로 로그인한다. 세션 ID와 CSRF 토큰을 새로 발급한다. */
    public void signIn(String email, boolean remember, HttpServletRequest request, HttpServletResponse response) {
        UserDetails user = userDetailsService.loadUserByUsername(email);
        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        dropOtherAccount(user, request);
        sessionAuthenticationStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        rememberMeServices.signedIn(request, response, authentication, remember);
    }

    /** 다른 계정의 세션에 남은 값을 넘겨받지 않는다. */
    private static void dropOtherAccount(UserDetails user, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
                instanceof SecurityContext previous && previous.getAuthentication() != null
                && !previous.getAuthentication().getName().equals(user.getUsername())) {
            session.invalidate();
        }
    }

    /** 로그인에 실패한 요청의 세션과 이 브라우저의 자동 로그인을 지운다. 이전 계정으로 남지 않게 한다. */
    public void discard(HttpServletRequest request, HttpServletResponse response) {
        rememberMeServices.forgetThisDevice(request, response);
        new SecurityContextLogoutHandler().logout(request, response, null);
    }
}
