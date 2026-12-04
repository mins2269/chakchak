package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 첫 방문 탭 안내의 버튼과 설정의 '안내 다시 보기' */
@Controller
@RequestMapping("/guide")
@RequiredArgsConstructor
public class GuideController {

    private final TabGuide tabGuide;

    @PostMapping("/next")
    public String next(@AuthenticationPrincipal LoginUser loginUser, @RequestParam GuideTab tab,
                       HttpServletRequest request, HttpServletResponse response) {
        GuideTab next = tab.next();
        tabGuide.continueTo(next, loginUser.getId(), request, response);
        return "redirect:" + next.getPath();
    }

    @PostMapping("/skip")
    public String skip(@AuthenticationPrincipal LoginUser loginUser, @RequestParam GuideTab tab,
                       HttpServletRequest request, HttpServletResponse response) {
        tabGuide.close(loginUser.getId(), request, response);
        return "redirect:" + tab.getPath();
    }

    @PostMapping("/finish")
    public String finish(@AuthenticationPrincipal LoginUser loginUser,
                         HttpServletRequest request, HttpServletResponse response) {
        tabGuide.close(loginUser.getId(), request, response);
        return "redirect:/";
    }

    @PostMapping("/replay")
    public String replay(@AuthenticationPrincipal LoginUser loginUser,
                         HttpServletRequest request, HttpServletResponse response) {
        tabGuide.replay(loginUser.getId(), request, response);
        return "redirect:/";
    }
}
