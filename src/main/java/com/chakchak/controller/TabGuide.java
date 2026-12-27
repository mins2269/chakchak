package com.chakchak.controller;

import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

/**
 * 첫 방문 탭 안내. 본 탭은 계정별 쿠키에 남긴다. 값은 "s" 또는 "r"(설정의 '다시 보기') 뒤에 본 단계의 번호다.
 * 가입 때는 쿠키를 심지 않으므로, 쿠키가 없으면 아직 아무것도 보지 않은 것이다.
 */
@Component
public class TabGuide {

    private static final String COOKIE_PREFIX = "chakchak-guide-";
    private static final Duration COOKIE_AGE = Duration.ofDays(365);

    private final UserService userService;
    private final boolean secureCookies;

    public TabGuide(UserService userService, @Value("${app.security.secure-cookies}") boolean secureCookies) {
        this.userService = userService;
        this.secureCookies = secureCookies;
    }

    /** 이 탭의 안내를 보여줄 차례면 화면에 넣고 본 것으로 남긴다. */
    public void show(GuideTab tab, Long userId, HttpServletRequest request, HttpServletResponse response,
                     Model model) {
        State state = read(userId, request);
        // 홈에는 단계가 둘이다. 같은 화면의 단계 가운데 아직 안 본 첫 단계를 보여준다.
        GuideTab step = Arrays.stream(GuideTab.values())
                .filter(each -> each.getPath().equals(tab.getPath()) && !state.seen().contains(each))
                .findFirst().orElse(null);
        if (step == null || !(state.replay() || userService.isNewAccount(userId))) {
            return;
        }
        state.seen().add(step);
        write(userId, state, request, response);
        model.addAttribute("guide", step);
    }

    /** '다음': 다음 탭의 안내는 이미 본 탭이어도 이어서 보여준다. */
    public void continueTo(GuideTab next, Long userId, HttpServletRequest request, HttpServletResponse response) {
        State state = read(userId, request);
        state.seen().remove(next);
        write(userId, state, request, response);
    }

    /** '건너뛰기'와 '시작하기': 남은 안내를 모두 끈다. */
    public void close(Long userId, HttpServletRequest request, HttpServletResponse response) {
        write(userId, new State(false, EnumSet.allOf(GuideTab.class)), request, response);
    }

    /** 가입 기간과 상관없이 처음부터 다시 보여준다. */
    public void replay(Long userId, HttpServletRequest request, HttpServletResponse response) {
        write(userId, new State(true, EnumSet.noneOf(GuideTab.class)), request, response);
    }

    private State read(Long userId, HttpServletRequest request) {
        String value = "";
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (cookie.getName().equals(COOKIE_PREFIX + userId)) {
                    value = cookie.getValue();
                }
            }
        }
        Set<GuideTab> seen = EnumSet.noneOf(GuideTab.class);
        for (GuideTab tab : GuideTab.values()) {
            if (value.contains(String.valueOf(tab.getCode()))) {
                seen.add(tab);
            }
        }
        return new State(value.startsWith("r"), seen);
    }

    private void write(Long userId, State state, HttpServletRequest request, HttpServletResponse response) {
        StringBuilder value = new StringBuilder(state.replay() ? "r" : "s");
        state.seen().forEach(tab -> value.append(tab.getCode()));
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_PREFIX + userId, value.toString())
                .path("/")
                .maxAge(COOKIE_AGE)
                .httpOnly(true)
                .sameSite("Lax")
                .secure(secureCookies || request.isSecure())
                .build()
                .toString());
    }

    private record State(boolean replay, Set<GuideTab> seen) {
    }
}
