package com.chakchak.controller;

import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

/**
 * 1번부터 차례로 보여주는 사용 안내. 진행한 곳은 계정별 쿠키에 "s-2-가입시각" 꼴로 남긴다.
 * 앞 글자가 r이면 설정의 '다시 보기', 가운데는 지금 보여줄 단계다. 화면에 띄우는 것만으로는 넘어가지 않고
 * '다음'·'건너뛰기'를 눌러야 바뀐다.
 * 계정 번호가 다시 쓰여도(DB를 새로 만든 경우) 예전 계정의 기록을 쓰지 않도록 가입 시각을 함께 본다.
 */
@Component
public class TabGuide {

    private static final String COOKIE_PREFIX = "chakchak-guide-";
    private static final Duration COOKIE_AGE = Duration.ofDays(365);
    private static final int DONE = GuideTab.values().length + 1;

    private final UserService userService;
    private final boolean secureCookies;

    public TabGuide(UserService userService, @Value("${app.security.secure-cookies}") boolean secureCookies) {
        this.userService = userService;
        this.secureCookies = secureCookies;
    }

    /** 지금 단계가 이 화면의 것이면 화면에 넣는다. */
    public void show(GuideTab tab, Long userId, HttpServletRequest request, Model model) {
        State state = read(userId, request);
        if (state.step() == DONE) {
            return;
        }
        GuideTab current = GuideTab.values()[state.step() - 1];
        if (current.getPath().equals(tab.getPath()) && (state.replay() || userService.isNewAccount(userId))) {
            model.addAttribute("guide", current);
        }
    }

    /** '다음' */
    public void continueTo(GuideTab next, Long userId, HttpServletRequest request, HttpServletResponse response) {
        write(userId, new State(read(userId, request).replay(), next.getNumber()), request, response);
    }

    /** '건너뛰기'와 '시작하기': 남은 안내를 모두 끈다. */
    public void close(Long userId, HttpServletRequest request, HttpServletResponse response) {
        write(userId, new State(false, DONE), request, response);
    }

    /** 가입 기간과 상관없이 처음부터 다시 보여준다. */
    public void replay(Long userId, HttpServletRequest request, HttpServletResponse response) {
        write(userId, new State(true, 1), request, response);
    }

    private State read(Long userId, HttpServletRequest request) {
        String stamp = userService.accountStamp(userId);
        State state = new State(false, 1);
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                String[] parts = cookie.getValue().split("-");
                if (cookie.getName().equals(COOKIE_PREFIX + userId) && parts.length == 3 && parts[2].equals(stamp)
                        && parts[1].matches("[1-" + DONE + "]")) {
                    state = new State(parts[0].equals("r"), Integer.parseInt(parts[1]));
                }
            }
        }
        return state;
    }

    private void write(Long userId, State state, HttpServletRequest request, HttpServletResponse response) {
        String value = (state.replay() ? "r" : "s") + "-" + state.step() + "-" + userService.accountStamp(userId);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_PREFIX + userId, value)
                .path("/")
                .maxAge(COOKIE_AGE)
                .httpOnly(true)
                .sameSite("Lax")
                .secure(secureCookies || request.isSecure())
                .build()
                .toString());
    }

    private record State(boolean replay, int step) {
    }
}
