package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** 개인정보처리방침과 이용약관. 가입 전에도 읽는다. */
@Controller
public class PolicyController {

    @GetMapping("/privacy")
    public String privacy(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("signedIn", loginUser != null);
        return "privacy";
    }

    @GetMapping("/terms")
    public String terms(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("signedIn", loginUser != null);
        return "terms";
    }
}
