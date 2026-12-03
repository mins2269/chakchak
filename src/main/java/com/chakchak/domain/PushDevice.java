package com.chakchak.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * 브라우저가 알려준 푸시 구독 정보. endpoint는 서버가 요청을 보내는 주소이므로 알려진 푸시 서비스만 받는다.
 * (임의의 주소를 받으면 서버가 내부망으로 요청할 수 있다)
 */
public record PushDevice(String endpoint, String p256dh, String auth) {

    public static final int ENDPOINT_MAX_LENGTH = 2048;
    public static final int P256DH_MAX_LENGTH = 200;
    public static final int AUTH_MAX_LENGTH = 100;

    /** Apple(아이폰·Safari), Google(Chrome), Mozilla(Firefox), Microsoft(Edge) */
    private static final String GOOGLE_HOST = "fcm.googleapis.com";
    private static final List<String> HOST_SUFFIXES =
            List.of(".push.apple.com", ".push.services.mozilla.com", ".notify.windows.com");

    public PushDevice {
        if (!isPushServiceUrl(endpoint)
                || !isKey(p256dh, P256DH_MAX_LENGTH, 65) || !isKey(auth, AUTH_MAX_LENGTH, 16)) {
            throw new InvalidPushSubscriptionException();
        }
    }

    public static String hashOf(String endpoint) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(endpoint.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isPushServiceUrl(String value) {
        if (value == null || value.length() > ENDPOINT_MAX_LENGTH) {
            return false;
        }
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return false;
            }
            String name = host.toLowerCase(Locale.ROOT);
            return name.equals(GOOGLE_HOST) || HOST_SUFFIXES.stream().anyMatch(name::endsWith);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Base64 URL로 적은 정해진 길이의 값인지 확인한다. */
    private static boolean isKey(String value, int maxLength, int bytes) {
        if (value == null || value.length() > maxLength) {
            return false;
        }
        try {
            return Base64.getUrlDecoder().decode(value).length == bytes;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
