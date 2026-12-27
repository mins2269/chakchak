package com.chakchak.controller;

import com.chakchak.security.GoogleSession;
import com.chakchak.security.SignInProcessor;
import com.chakchak.service.DuplicateEmailException;
import com.chakchak.service.SignupFullException;
import com.chakchak.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Slf4j
@Controller
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final SignInProcessor signInProcessor;

    @GetMapping("/login")
    public String loginForm(HttpSession session) {
        GoogleSession.forgetPendingSignup(session);
        return "login";
    }

    /** 예전 주소. 로그인과 가입은 한 화면이다. */
    @GetMapping("/signup")
    public String signupForm() {
        return "redirect:/login";
    }

    /** '자동 로그인' 선택을 기억하고 구글로 보낸다. */
    @PostMapping("/auth/google")
    public String toGoogle(@RequestParam(name = "remember-me", defaultValue = "false") boolean remember,
                           HttpSession session) {
        GoogleSession.leaveFor(session, new GoogleSession.Intent(null, remember));
        return "redirect:/oauth2/authorization/google";
    }

    /** 처음 온 구글 계정의 가입 동의 */
    @GetMapping("/join")
    public String joinForm(HttpSession session, Model model) {
        GoogleSession.PendingSignup pending = GoogleSession.pendingSignup(session);
        return pending == null ? "redirect:/login" : join(model, pending, userService.isSignupFull());
    }

    @PostMapping("/join")
    public String join(@RequestParam(defaultValue = "false") boolean storageAgreed, Model model,
                       HttpServletRequest request, HttpServletResponse response) {
        GoogleSession.PendingSignup pending = GoogleSession.pendingSignup(request.getSession(false));
        if (pending == null) {
            return "redirect:/login";
        }
        if (!storageAgreed) {
            model.addAttribute("error", "이미지 저장에 동의해야 가입할 수 있습니다.");
            return join(model, pending, userService.isSignupFull());
        }
        String email;
        try {
            email = userService.signUp(pending.googleSub(), pending.email());
        } catch (SignupFullException e) {
            return join(model, pending, true);
        } catch (DuplicateEmailException e) {
            GoogleSession.forgetPendingSignup(request.getSession());
            return "redirect:/login?taken";
        }
        GoogleSession.forgetPendingSignup(request.getSession());
        return signInAfterSignup(email, pending.remember(), request, response);
    }

    /** 가입 직후에 한 번 보여주는 홈 화면 추가 안내 */
    @GetMapping("/welcome")
    public String welcome(Model model) {
        model.addAttribute("welcome", true);
        return "home-screen-guide";
    }

    private static String join(Model model, GoogleSession.PendingSignup pending, boolean full) {
        model.addAttribute("email", pending.email());
        model.addAttribute("full", full);
        return "join";
    }

    /** 가입은 이미 저장됐으므로, 로그인에 실패하면 다시 가입하지 않고 로그인하도록 안내한다. */
    private String signInAfterSignup(String email, boolean remember,
                                     HttpServletRequest request, HttpServletResponse response) {
        try {
            signInProcessor.signIn(email, remember, request, response);
            return "redirect:/welcome";
        } catch (RuntimeException e) {
            log.error("가입 후 로그인에 실패했습니다.", e);
            signInProcessor.discard(request, response);
            return "redirect:/login?signup";
        }
    }
}
