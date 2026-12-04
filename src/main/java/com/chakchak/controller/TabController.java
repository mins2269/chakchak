package com.chakchak.controller;

import com.chakchak.security.LoginUser;
import com.chakchak.service.AiConsentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 설정 탭: 목록, AI 분석 동의, 홈 화면 추가 안내 */
@Controller
@RequestMapping("/settings")
@RequiredArgsConstructor
public class TabController {

    private final TabGuide tabGuide;
    private final AiConsentService aiConsentService;

    @GetMapping
    public String settings(@AuthenticationPrincipal LoginUser loginUser,
                           HttpServletRequest request, HttpServletResponse response, Model model) {
        model.addAttribute("aiAgreed", aiConsentService.hasAgreed(loginUser.getId()));
        tabGuide.show(GuideTab.SETTINGS, loginUser.getId(), request, response, model);
        return "settings";
    }

    @GetMapping("/ai")
    public String aiConsent(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("aiAgreed", aiConsentService.hasAgreed(loginUser.getId()));
        return "settings-ai";
    }

    @PostMapping("/ai")
    public String changeAiConsent(@AuthenticationPrincipal LoginUser loginUser, @RequestParam boolean agree,
                                  RedirectAttributes redirectAttributes) {
        if (agree) {
            aiConsentService.agree(loginUser.getId());
            redirectAttributes.addFlashAttribute("message", "AI 분석에 동의했어요.");
        } else {
            aiConsentService.withdraw(loginUser.getId());
            redirectAttributes.addFlashAttribute("message", "동의를 철회했어요. 추출한 글자와 적용 전 AI 제안을 삭제했어요.");
        }
        return "redirect:/settings";
    }

    @GetMapping("/home-screen")
    public String homeScreenGuide() {
        return "home-screen-guide";
    }
}
