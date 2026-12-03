package com.chakchak.push;

import com.chakchak.domain.PushDevice;
import com.interaso.webpush.VapidKeys;
import com.interaso.webpush.WebPush;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 웹 푸시 전송. 암호화와 VAPID 헤더는 라이브러리가 만들고, 전송은 시간 제한이 있고
 * 리다이렉트를 따라가지 않는 클라이언트로 한다. endpoint는 비밀값이므로 로그에 남기지 않는다.
 */
@Slf4j
@Component
public class WebPushSender implements PushSender {

    /** 기기가 꺼져 있을 때 푸시 서비스가 보관하는 시간(초) */
    private static final int TTL_SECONDS = 24 * 60 * 60;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int LOGGED_BODY_LENGTH = 200;

    private final HttpClient client;
    private final WebPush webPush;
    private final String publicKey;

    @Autowired
    public WebPushSender(@Value("${app.push.vapid.public-key:}") String publicKey,
                         @Value("${app.push.vapid.private-key:}") String privateKey,
                         @Value("${app.push.vapid.subject:}") String subject) {
        this(publicKey, privateKey, subject, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    }

    WebPushSender(String publicKey, String privateKey, String subject, HttpClient client) {
        this.client = client;
        if (publicKey.isBlank() && privateKey.isBlank()) {
            // 키가 없으면 푸시만 끄고 앱은 실행한다.
            this.webPush = null;
            this.publicKey = "";
            return;
        }
        if (publicKey.isBlank() || privateKey.isBlank() || subject.isBlank()) {
            throw new IllegalStateException("웹 푸시를 쓰려면 VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY, VAPID_SUBJECT를 모두 설정해야 합니다.");
        }
        this.publicKey = publicKey.strip();
        this.webPush = new WebPush(subject.strip(),
                VapidKeys.fromUncompressedBytes(this.publicKey, privateKey.strip()));
    }

    @Override
    public boolean isConfigured() {
        return webPush != null;
    }

    @Override
    public String publicKey() {
        return publicKey;
    }

    @Override
    public PushOutcome send(PushDevice device, String payload) {
        if (webPush == null) {
            throw new IllegalStateException("VAPID 키가 설정되지 않았습니다.");
        }
        URI uri = URI.create(device.endpoint());
        try {
            byte[] body = webPush.getBody(payload.getBytes(StandardCharsets.UTF_8),
                    Base64.getUrlDecoder().decode(device.p256dh()), Base64.getUrlDecoder().decode(device.auth()));
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            webPush.getHeaders(device.endpoint(), TTL_SECONDS, null, WebPush.Urgency.High)
                    .forEach(request::setHeader);
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return outcome(uri.getHost(), response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PushOutcome.FAILED;
        } catch (IOException | RuntimeException e) {
            // 예외 메시지에 endpoint가 담길 수 있어 종류만 남긴다.
            log.warn("푸시를 보내지 못했습니다. host={} error={}", uri.getHost(), e.getClass().getSimpleName());
            return PushOutcome.FAILED;
        }
    }

    private PushOutcome outcome(String host, int status, String body) {
        if (status >= 200 && status < 300) {
            return PushOutcome.SENT;
        }
        if (status == 404 || status == 410) {
            return PushOutcome.EXPIRED;
        }
        String reason = body == null ? "" : body.substring(0, Math.min(body.length(), LOGGED_BODY_LENGTH));
        log.warn("푸시 서비스가 거절했습니다. host={} status={} reason={}", host, status, reason);
        return PushOutcome.FAILED;
    }
}
