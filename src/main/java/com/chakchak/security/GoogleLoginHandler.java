package com.chakchak.security;

import java.io.IOException;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.chakchak.domain.User;
import com.chakchak.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Spring Security가 구글 응답(state, nonce, ID 토큰)을 확인한 뒤의 처리.
 * 구글 인증 자체는 퍼키의 로그인이 아니며, 로그인은 {@link SignInProcessor}만 한다.
 */
@Slf4j
@Component
public class GoogleLoginHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private final UserRepository userRepository;
    private final SignInProcessor signInProcessor;

    GoogleLoginHandler(UserRepository userRepository, SignInProcessor signInProcessor) {
        this.userRepository = userRepository;
        this.signInProcessor = signInProcessor;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OidcUser google = (OidcUser) authentication.getPrincipal();
        SecurityContextHolder.clearContext();
        GoogleSession.Intent intent = GoogleSession.takeIntent(request.getSession());
        if (intent.withdrawUserId() != null) {
            confirmWithdraw(request, response, google, intent.withdrawUserId());
            return;
        }
        if (!Boolean.TRUE.equals(google.getEmailVerified()) || google.getEmail() == null
                || google.getEmail().length() > User.EMAIL_MAX_LENGTH) {
            redirect(request, response, "/login?error");
            return;
        }
        User account = userRepository.findByGoogleSub(google.getSubject()).orElse(null);
        if (account != null) {
            try {
                signInProcessor.signIn(account.getEmail(), intent.remember(), request, response);
                redirect(request, response, "/");
            } catch (RuntimeException e) {
                log.error("구글 인증 후 로그인에 실패했습니다.", e);
                signInProcessor.discard(request, response);
                redirect(request, response, "/login?error");
            }
            return;
        }
        // 처음 보는 구글 계정. 이 브라우저에 남은 다른 계정의 로그인을 끝내고 동의를 받는다.
        signInProcessor.discard(request, response);
        if (userRepository.existsByEmail(User.normalizeEmail(google.getEmail()))) {
            redirect(request, response, "/login?taken");
            return;
        }
        GoogleSession.waitForConsent(request.getSession(true), new GoogleSession.PendingSignup(
                google.getSubject(), User.normalizeEmail(google.getEmail()), intent.remember(), Instant.now()));
        redirect(request, response, "/join");
    }

    /** 로그인한 계정의 구글 계정과 같을 때만 확인을 남긴다. 기존 로그인은 바꾸지 않는다. */
    private void confirmWithdraw(HttpServletRequest request, HttpServletResponse response, OidcUser google,
                                 Long userId) throws IOException {
        SecurityContext context = new HttpSessionSecurityContextRepository()
                .loadContext(new HttpRequestResponseHolder(request, response));
        Authentication current = context.getAuthentication();
        if (current == null || !(current.getPrincipal() instanceof LoginUser user)) {
            redirect(request, response, "/login");
            return;
        }
        boolean same = user.getId().equals(userId) && userRepository.findById(userId)
                .map(account -> account.getGoogleSub().equals(google.getSubject())).orElse(false);
        if (same) {
            GoogleSession.prove(request.getSession(), new GoogleSession.WithdrawProof(userId, Instant.now()));
        }
        redirect(request, response, same ? "/settings/withdraw" : "/settings/withdraw?mismatch");
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        // 코드만 남긴다. 이메일이나 토큰은 남기지 않는다.
        log.info("구글 로그인을 마치지 못했습니다. code={}", exception instanceof OAuth2AuthenticationException oauth
                ? oauth.getError().getErrorCode() : exception.getClass().getSimpleName());
        boolean withdrawing = GoogleSession.takeIntent(request.getSession()).withdrawUserId() != null;
        redirect(request, response, withdrawing ? "/settings/withdraw?failed" : "/login?error");
    }

    private static void redirect(HttpServletRequest request, HttpServletResponse response, String path)
            throws IOException {
        response.sendRedirect(request.getContextPath() + path);
    }
}
