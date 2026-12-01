package com.chakchak.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/** 가입 직후 로그인. 로그인 화면과 같이 세션 ID·CSRF 토큰 교체와 자동 로그인을 처리한다. */
@Component
@RequiredArgsConstructor
public class SignInProcessor {

    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final DeviceRememberMeServices rememberMeServices;

    public void signIn(String email, String password, HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(email, password));
        sessionAuthenticationStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        // 요청에 remember-me 값이 있을 때만 토큰을 발급한다.
        rememberMeServices.loginSuccess(request, response, authentication);
    }

    /** 로그인에 실패한 요청의 세션과 이 브라우저의 자동 로그인을 지운다. 이전 계정으로 남지 않게 한다. */
    public void discard(HttpServletRequest request, HttpServletResponse response) {
        rememberMeServices.forgetThisDevice(request, response);
        new SecurityContextLogoutHandler().logout(request, response, null);
    }
}
