package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import com.chakchak.service.ScreenshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class HomeController {

    private final ScreenshotService screenshotService;

    @GetMapping("/")
    public String home(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
        model.addAttribute("folders", screenshotService.recentFolders(loginUser.getId()));
        return "home";
    }
}
