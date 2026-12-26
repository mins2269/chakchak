package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import com.chakchak.service.LibraryService;
import com.chakchak.service.ScreenshotService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequiredArgsConstructor
public class HomeController {

    private final TabGuide tabGuide;
    private final LibraryService libraryService;
    private final ScreenshotService screenshotService;

    @GetMapping("/")
    public String home(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(defaultValue = "false") boolean stopped,
                       @RequestParam(defaultValue = "false") boolean skipped,
                       HttpServletRequest request, HttpServletResponse response, Model model) {
        // 로그인하지 않은 사람에게는 첫 화면(랜딩)을 보여준다. 홈 화면 앱은 그 화면에서 로그인으로 바꾼다. (standalone.js)
        if (loginUser == null) {
            return "landing";
        }
        // 사용자 모드에서 '중단'을 누르고 온 경우
        if (stopped) {
            model.addAttribute("message", "임시 저장했어요. 이어서 정리할 수 있어요.");
        }
        if (skipped) {
            model.addAttribute("message", "정리하지 않았어요. 다음에 해 주세요.");
        }
        model.addAttribute("home", libraryService.home(loginUser.getId()));
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
        model.addAttribute("folders", screenshotService.recentFolders(loginUser.getId()));
        tabGuide.show(GuideTab.HOME, loginUser.getId(), request, response, model);
        return "home";
    }
}
