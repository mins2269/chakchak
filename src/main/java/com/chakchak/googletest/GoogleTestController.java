package com.chakchak.googletest;

import java.security.SecureRandom;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 아이폰 홈 화면 앱에서 구글에 다녀올 수 있는지 보는 임시 시험 화면. (0단계)
 * 계정을 만들거나 로그인하지 않는다. 시험이 끝나면 이 패키지를 지운다.
 */
@Controller
@Conditional(GoogleKeysPresent.class)
class GoogleTestController {

    private final SecureRandom random = new SecureRandom();

    @GetMapping("/google-test")
    String page(HttpSession session, Model model, HttpServletResponse response) {
        response.setHeader("X-Robots-Tag", "noindex");
        model.addAttribute("marker", session.getAttribute(GoogleTestResult.MARKER_KEY));
        model.addAttribute("result", session.getAttribute(GoogleTestResult.SESSION_KEY));
        return "google-test";
    }

    @PostMapping("/google-test/start")
    String start(HttpSession session) {
        session.removeAttribute(GoogleTestResult.SESSION_KEY);
        session.setAttribute(GoogleTestResult.MARKER_KEY, String.format("%04d", random.nextInt(10_000)));
        return "redirect:/oauth2/authorization/google";
    }
}
