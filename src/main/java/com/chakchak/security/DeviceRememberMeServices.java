package com.chakchak.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.InvalidCookieException;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;

/** 새로 로그인하면 이 브라우저에 남아 있던 자동 로그인을 먼저 지운다. */
@Slf4j
public class DeviceRememberMeServices extends PersistentTokenBasedRememberMeServices {

    private final LoginTokenRepository tokenRepository;

    public DeviceRememberMeServices(String key, UserDetailsService userDetailsService,
                                    LoginTokenRepository tokenRepository) {
        super(key, userDetailsService, tokenRepository);
        this.tokenRepository = tokenRepository;
    }

    /** 로그인 화면과 가입에서 호출한다. '자동 로그인'을 선택하지 않아도 이전 쿠키는 남기지 않는다. */
    @Override
    public void loginSuccess(HttpServletRequest request, HttpServletResponse response,
                             Authentication authentication) {
        forgetThisDevice(request, response);
        // 선택한 경우 새 쿠키가 뒤에 추가되어 위의 만료 쿠키를 대신한다.
        super.loginSuccess(request, response, authentication);
    }

    /** 이 브라우저의 쿠키와 토큰만 지운다. 같은 사용자의 다른 기기는 유지한다. */
    public void forgetThisDevice(HttpServletRequest request, HttpServletResponse response) {
        String cookie = extractRememberMeCookie(request);
        if (cookie == null) {
            return;
        }
        cancelCookie(request, response);
        try {
            String[] tokens = decodeCookie(cookie);
            if (tokens.length == 2) {
                tokenRepository.removeSeries(tokens[0]);
            }
        } catch (InvalidCookieException e) {
            // 읽을 수 없는 쿠키는 만료시키는 것으로 충분하다.
        } catch (DataAccessException e) {
            // 쿠키는 이미 만료시켰으므로 로그인은 계속 진행한다.
            log.error("이전 자동 로그인 토큰을 지우지 못했습니다.", e);
        }
    }
}
