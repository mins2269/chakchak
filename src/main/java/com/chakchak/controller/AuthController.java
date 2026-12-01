package com.chakchak.controller;

import com.chakchak.dto.SignupRequest;
import com.chakchak.security.SignInProcessor;
import com.chakchak.service.DuplicateEmailException;
import com.chakchak.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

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
                signInProcessor.signIn(signupRequest.getEmail(), signupRequest.getPassword(), request, response);
                return "redirect:/";
            } catch (DuplicateEmailException e) {
                bindingResult.rejectValue("email", "duplicate", "이미 가입한 이메일입니다.");
            }
        }
        model.addAttribute("rememberMeChecked", request.getParameter("remember-me") != null);
        return "signup";
    }
}
