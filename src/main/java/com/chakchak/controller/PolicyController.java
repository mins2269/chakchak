package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 개인정보처리방침과 이용약관. 가입 전에도 읽는다. */
@Controller
public class PolicyController {

    /** 첫 화면(랜딩)에서 열었다는 표시. 뒤로 가기가 그 화면으로 간다. */
    private static final String FROM_LANDING = "landing";
    /** 가입 동의 화면에서 열었다는 표시. 뒤로 가면 동의를 이어 간다. */
    private static final String FROM_JOIN = "join";

    @GetMapping("/privacy")
    public String privacy(@AuthenticationPrincipal LoginUser loginUser,
                          @RequestParam(required = false) String from, Model model) {
        back(loginUser, from, model);
        return "privacy";
    }

    @GetMapping("/terms")
    public String terms(@AuthenticationPrincipal LoginUser loginUser,
                        @RequestParam(required = false) String from, Model model) {
        back(loginUser, from, model);
        return "terms";
    }

    private static void back(LoginUser loginUser, String from, Model model) {
        model.addAttribute("signedIn", loginUser != null);
        model.addAttribute("fromLanding", FROM_LANDING.equals(from));
        model.addAttribute("fromJoin", FROM_JOIN.equals(from));
    }
}
