package com.chakchak.controller;

import com.chakchak.security.DeletedAccounts;
import com.chakchak.security.GoogleSession;
import com.chakchak.security.LoginUser;
import com.chakchak.security.SignInProcessor;
import com.chakchak.service.AccountDeletionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** 회원 탈퇴. 그 계정의 구글 계정으로 다시 인증한 뒤 한 번 더 눌러야 지운다. */
@Controller
@RequestMapping("/settings/withdraw")
@RequiredArgsConstructor
public class AccountController {

    private final AccountDeletionService accountDeletionService;
    private final SignInProcessor signInProcessor;
    private final DeletedAccounts deletedAccounts;

    @GetMapping
    public String confirm(@AuthenticationPrincipal LoginUser loginUser, HttpSession session, Model model) {
        model.addAttribute("confirmed", GoogleSession.hasProof(session, loginUser.getId()));
        return "withdraw";
    }

    @PostMapping("/google")
    public String toGoogle(@AuthenticationPrincipal LoginUser loginUser, HttpSession session) {
        GoogleSession.leaveFor(session, new GoogleSession.Intent(loginUser.getId(), false));
        return "redirect:/oauth2/authorization/google";
    }

    @PostMapping
    public String withdraw(@AuthenticationPrincipal LoginUser loginUser,
                           HttpServletRequest request, HttpServletResponse response) {
        if (!GoogleSession.takeProof(request.getSession(false), loginUser.getId())) {
            return "redirect:/settings/withdraw";
        }
        accountDeletionService.delete(loginUser.getId());
        deletedAccounts.add(loginUser);
        // 이 브라우저의 자동 로그인 쿠키와 세션을 지운다.
        signInProcessor.discard(request, response);
        return "redirect:/login?withdrawn";
    }
}
