package com.chakchak.security;

import com.chakchak.service.PushService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;

/**
 * 로그아웃하면 현재 기기의 푸시 구독만 지운다. 어느 기기인지는 로그아웃 폼이 보내는 endpoint로 안다.
 * (logout-push.js)
 */
@Slf4j
@RequiredArgsConstructor
public class PushLogoutHandler implements LogoutHandler {

    static final String ENDPOINT_PARAMETER = "pushEndpoint";

    private final PushService pushService;

    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        String endpoint = request.getParameter(ENDPOINT_PARAMETER);
        if (endpoint == null || endpoint.isBlank()
                || authentication == null || !(authentication.getPrincipal() instanceof LoginUser user)) {
            return;
        }
        try {
            pushService.removeDevice(user.getId(), endpoint);
        } catch (DataAccessException e) {
            // 로그아웃은 계속 진행한다.
            log.error("로그아웃한 기기의 푸시 구독을 지우지 못했습니다.", e);
        }
    }
}
