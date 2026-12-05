package com.chakchak.controller;

import com.chakchak.dto.SignupRequest;
import com.chakchak.security.SignInProcessor;
import com.chakchak.service.DuplicateEmailException;
import com.chakchak.service.SignupFullException;
import com.chakchak.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Slf4j
@Controller
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final SignInProcessor signInProcessor;

    @GetMapping("/login")
    public String loginForm() {
        return "login";
    }

    @GetMapping("/signup")
    public String signupForm(Model model) {
        model.addAttribute("full", userService.isSignupFull());
        model.addAttribute("signupRequest", new SignupRequest());
        model.addAttribute("rememberMeChecked", true);
        return "signup";
    }

    @PostMapping("/signup")
    public String signup(@Valid @ModelAttribute SignupRequest signupRequest, BindingResult bindingResult,
                         Model model, HttpServletRequest request, HttpServletResponse response) {
        if (!bindingResult.hasErrors()) {
            try {
                userService.signUp(signupRequest.getEmail(), signupRequest.getPassword());
                return signInAfterSignup(signupRequest, request, response);
            } catch (DuplicateEmailException e) {
                bindingResult.rejectValue("email", "duplicate", "이미 가입한 이메일입니다.");
            } catch (SignupFullException e) {
                model.addAttribute("full", true);
                return "signup";
            }
        }
        model.addAttribute("full", userService.isSignupFull());
        model.addAttribute("rememberMeChecked", request.getParameter("remember-me") != null);
        return "signup";
    }

    /** 가입 직후에 한 번 보여주는 홈 화면 추가 안내 */
    @GetMapping("/welcome")
    public String welcome(Model model) {
        model.addAttribute("welcome", true);
        return "home-screen-guide";
    }

    /** 가입은 이미 저장됐으므로, 로그인에 실패하면 다시 가입하지 않고 로그인하도록 안내한다. */
    private String signInAfterSignup(SignupRequest signupRequest,
                                     HttpServletRequest request, HttpServletResponse response) {
        try {
            signInProcessor.signIn(signupRequest.getEmail(), signupRequest.getPassword(), request, response);
            return "redirect:/welcome";
        } catch (RuntimeException e) {
            log.error("가입 후 로그인에 실패했습니다.", e);
            signInProcessor.discard(request, response);
            return "redirect:/login?signup";
        }
    }
}
