package com.chakchak.controller;

import com.chakchak.security.DeletedAccounts;
import com.chakchak.security.LoginAttemptLimiter;
import com.chakchak.security.LoginUser;
import com.chakchak.security.SignInProcessor;
import com.chakchak.service.AccountDeletionService;
import com.chakchak.service.WrongPasswordException;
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

/** 회원 탈퇴. 비밀번호를 다시 확인하며, 틀린 시도는 로그인과 같은 제한(이메일+IP)으로 센다. */
@Controller
@RequestMapping("/settings/withdraw")
@RequiredArgsConstructor
public class AccountController {

    private final AccountDeletionService accountDeletionService;
    private final LoginAttemptLimiter attemptLimiter;
    private final SignInProcessor signInProcessor;
    private final DeletedAccounts deletedAccounts;

    @GetMapping
    public String confirm() {
        return "withdraw";
    }

    @PostMapping
    public String withdraw(@AuthenticationPrincipal LoginUser loginUser,
                           @RequestParam(defaultValue = "") String password,
                           HttpServletRequest request, HttpServletResponse response, Model model) {
        String email = loginUser.getUsername();
        String ip = request.getRemoteAddr();
        if (!attemptLimiter.tryStart(email, ip)) {
            model.addAttribute("error", "비밀번호 확인 시도가 많아 잠시 막았어요. 5분 뒤에 다시 시도해 주세요.");
            return "withdraw";
        }
        try {
            accountDeletionService.delete(loginUser.getId(), password);
        } catch (WrongPasswordException e) {
            attemptLimiter.failed(email, ip);
            model.addAttribute("error", "비밀번호가 맞지 않아요.");
            return "withdraw";
        } catch (RuntimeException e) {
            attemptLimiter.cancelled(email, ip);
            throw e;
        }
        attemptLimiter.succeeded(email, ip);
        deletedAccounts.add(loginUser);
        // 이 브라우저의 자동 로그인 쿠키와 세션을 지운다.
        signInProcessor.discard(request, response);
        return "redirect:/login?withdrawn";
    }
}
