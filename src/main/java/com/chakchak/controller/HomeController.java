package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import com.chakchak.service.ScreenshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequiredArgsConstructor
public class HomeController {

    private final ScreenshotService screenshotService;

    @GetMapping("/")
    public String home(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(defaultValue = "false") boolean stopped, Model model) {
        // 사용자 모드에서 '중단'을 누르고 온 경우
        if (stopped) {
            model.addAttribute("message", "임시 저장했어요. 이어서 정리할 수 있어요.");
        }
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
        model.addAttribute("folders", screenshotService.recentFolders(loginUser.getId()));
        return "home";
    }
}
