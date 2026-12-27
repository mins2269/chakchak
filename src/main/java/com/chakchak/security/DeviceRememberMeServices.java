package com.chakchak.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.rememberme.InvalidCookieException;
import org.springframework.security.web.authentication.rememberme.PersistentRememberMeToken;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;

/**
 * Spring Security의 자동 로그인에 다음을 더한다.
 * <ul>
 * <li>새로 로그인하면 이 브라우저에 남아 있던 자동 로그인을 먼저 지운다.</li>
 * <li>같은 쿠키를 든 요청이 동시에 와도 도난으로 판단하지 않는다. 같은 기기의 요청은 순서대로 처리하고,
 * 토큰을 바꾼 직후 {@link #PREVIOUS_TOKEN_GRACE} 동안은 이전 토큰도 인정한다.</li>
 * </ul>
 * 바꾼 기록은 메모리에 두므로 서버가 한 대일 때만 맞게 동작한다.
 */
@Slf4j
public class DeviceRememberMeServices extends PersistentTokenBasedRememberMeServices {

    static final Duration PREVIOUS_TOKEN_GRACE = Duration.ofSeconds(10);

    private final LoginTokenRepository tokenRepository;
    private final Clock clock;
    /** series별 마지막 교체 */
    private final Map<String, Rotation> rotations = new ConcurrentHashMap<>();
    /** series를 나눠 맡는 잠금. series마다 만들지 않아 늘어나지 않는다. */
    private final Object[] locks = new Object[64];

    public DeviceRememberMeServices(String key, UserDetailsService userDetailsService,
                                    LoginTokenRepository tokenRepository, Clock clock) {
        super(key, userDetailsService, tokenRepository);
        this.tokenRepository = tokenRepository;
        this.clock = clock;
        Arrays.setAll(locks, i -> new Object());
    }

    @Override
    protected UserDetails processAutoLoginCookie(String[] cookieTokens, HttpServletRequest request,
                                                 HttpServletResponse response) {
        if (cookieTokens.length != 2) {
            return super.processAutoLoginCookie(cookieTokens, request, response);
        }
        String series = cookieTokens[0];
        String presented = cookieTokens[1];
        synchronized (locks[Math.floorMod(series.hashCode(), locks.length)]) {
            PersistentRememberMeToken current = justReplaced(series, presented);
            if (current != null) {
                // 새 쿠키는 토큰을 바꾼 요청의 응답에 있으므로 다시 보내지 않는다.
                return getUserDetailsService().loadUserByUsername(current.getUsername());
            }
            UserDetails user = super.processAutoLoginCookie(cookieTokens, request, response);
            remember(series, presented);
            return user;
        }
    }

    /** @return 방금 바꾼 이전 토큰이고 그 뒤로 로그아웃이나 다른 교체가 없었으면 지금의 토큰, 아니면 null */
    private PersistentRememberMeToken justReplaced(String series, String presented) {
        Rotation rotation = rotations.get(series);
        if (rotation == null || rotation.isExpired(clock.instant()) || !rotation.previous().equals(presented)) {
            return null;
        }
        PersistentRememberMeToken current = tokenRepository.getTokenForSeries(series);
        return current != null && current.getTokenValue().equals(rotation.replacement()) ? current : null;
    }

    private void remember(String series, String previous) {
        Instant now = clock.instant();
        rotations.values().removeIf(rotation -> rotation.isExpired(now));
        PersistentRememberMeToken current = tokenRepository.getTokenForSeries(series);
        if (current != null) {
            rotations.put(series, new Rotation(previous, current.getTokenValue(), now));
        }
    }

    /** 로그인할 때 호출한다. '자동 로그인'을 선택하지 않아도 이전 쿠키는 남기지 않는다. */
    public void signedIn(HttpServletRequest request, HttpServletResponse response, Authentication authentication,
                         boolean remember) {
        forgetThisDevice(request, response);
        if (remember) {
            // 새 쿠키가 뒤에 추가되어 위의 만료 쿠키를 대신한다.
            super.onLoginSuccess(request, response, authentication);
        }
    }

    /** 이 브라우저의 쿠키와 토큰만 지운다. 같은 사용자의 다른 기기는 유지한다. */
    public void forgetThisDevice(HttpServletRequest request, HttpServletResponse response) {
        String cookie = extractRememberMeCookie(request);
        if (cookie == null) {
            return;
        }
        cancelCookie(request, response);
        try {
            String[] tokens = decodeCookie(cookie);
            if (tokens.length == 2) {
                tokenRepository.removeSeries(tokens[0]);
            }
        } catch (InvalidCookieException e) {
            // 읽을 수 없는 쿠키는 만료시키는 것으로 충분하다.
        } catch (DataAccessException e) {
            // 쿠키는 이미 만료시켰으므로 로그인은 계속 진행한다.
            log.error("이전 자동 로그인 토큰을 지우지 못했습니다.", e);
        }
    }

    private record Rotation(String previous, String replacement, Instant at) {

        boolean isExpired(Instant now) {
            return !now.isBefore(at.plus(PREVIOUS_TOKEN_GRACE));
        }
    }
}
