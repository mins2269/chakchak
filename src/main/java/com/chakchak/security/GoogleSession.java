package com.chakchak.security;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpSession;

/** 구글에 다녀오는 동안과 그 직후에 세션에 두는 값. 어느 것도 로그인 상태가 아니다. */
public final class GoogleSession {

    private static final String INTENT = GoogleSession.class.getName() + ".intent";
    private static final String PENDING = GoogleSession.class.getName() + ".pendingSignup";
    private static final String PROOF = GoogleSession.class.getName() + ".withdrawProof";

    /** 동의 화면에 머물 수 있는 시간 */
    public static final Duration PENDING_VALIDITY = Duration.ofMinutes(10);
    /** 다시 확인한 뒤 탈퇴를 누를 수 있는 시간 */
    public static final Duration PROOF_VALIDITY = Duration.ofMinutes(5);

    /**
     * 구글로 떠나는 이유.
     *
     * @param withdrawUserId 탈퇴 확인이면 그 계정, 로그인이면 null
     * @param remember       '자동 로그인' 선택
     */
    public record Intent(Long withdrawUserId, boolean remember) implements Serializable {
    }

    /** 구글 인증은 끝났고 가입 동의를 기다리는 사람 */
    public record PendingSignup(String googleSub, String email, boolean remember, Instant at) implements Serializable {
    }

    /** 탈퇴하려는 계정의 구글 계정으로 다시 인증했다. */
    public record WithdrawProof(Long userId, Instant at) implements Serializable {
    }

    private GoogleSession() {
    }

    public static void leaveFor(HttpSession session, Intent intent) {
        session.setAttribute(INTENT, intent);
    }

    /** 한 번만 쓴다. 없으면 자동 로그인 없는 로그인이다. */
    static Intent takeIntent(HttpSession session) {
        Intent intent = (Intent) session.getAttribute(INTENT);
        session.removeAttribute(INTENT);
        return intent != null ? intent : new Intent(null, false);
    }

    public static void waitForConsent(HttpSession session, PendingSignup pending) {
        session.setAttribute(PENDING, pending);
    }

    /** @return 아직 유효한 가입 대기, 없으면 null */
    public static PendingSignup pendingSignup(HttpSession session) {
        PendingSignup pending = session == null ? null : (PendingSignup) session.getAttribute(PENDING);
        return pending != null && Instant.now().isBefore(pending.at().plus(PENDING_VALIDITY)) ? pending : null;
    }

    public static void forgetPendingSignup(HttpSession session) {
        if (session != null) {
            session.removeAttribute(PENDING);
        }
    }

    public static void prove(HttpSession session, WithdrawProof proof) {
        session.setAttribute(PROOF, proof);
    }

    public static boolean hasProof(HttpSession session, Long userId) {
        WithdrawProof proof = session == null ? null : (WithdrawProof) session.getAttribute(PROOF);
        return proof != null && proof.userId().equals(userId)
                && Instant.now().isBefore(proof.at().plus(PROOF_VALIDITY));
    }

    /** 확인은 한 번만 쓴다. */
    public static boolean takeProof(HttpSession session, Long userId) {
        boolean proven = hasProof(session, userId);
        if (session != null) {
            session.removeAttribute(PROOF);
        }
        return proven;
    }
}
