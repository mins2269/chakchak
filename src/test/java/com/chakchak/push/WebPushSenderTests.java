package com.chakchak.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chakchak.domain.PushDevice;
import java.io.IOException;
import java.math.BigInteger;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

/** 외부로 보내지 않고 키 설정과 전송 요청을 확인한다. */
class WebPushSenderTests {

    private static final String SUBJECT = "https://example.com";
    private static final String DEVICE_KEY = deviceKey();

    private static String deviceKey() {
        try {
            return publicKey(keyPair());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void 키가_모두_없으면_푸시만_꺼진다() {
        WebPushSender sender = new WebPushSender("", "", "");

        assertThat(sender.isConfigured()).isFalse();
        assertThat(sender.publicKey()).isEmpty();
    }

    @Test
    void GenerateVapid_형식의_키를_읽는다() throws Exception {
        KeyPair pair = keyPair();

        WebPushSender sender = new WebPushSender(publicKey(pair), privateKey(pair), SUBJECT);

        assertThat(sender.isConfigured()).isTrue();
        assertThat(sender.publicKey()).hasSize(87);
    }

    @Test
    void 일부만_설정하거나_짝이_맞지_않으면_시작하지_않는다() throws Exception {
        KeyPair pair = keyPair();
        KeyPair another = keyPair();

        assertThatThrownBy(() -> new WebPushSender(publicKey(pair), "", SUBJECT))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new WebPushSender(publicKey(pair), privateKey(pair), ""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new WebPushSender(publicKey(pair), privateKey(another), SUBJECT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"201,SENT", "404,EXPIRED", "410,EXPIRED", "301,FAILED", "403,FAILED", "503,FAILED"})
    void 암호화한_요청을_보내고_응답_코드로_결과를_정한다(int status, PushOutcome expected) throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<String> response = response(status);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        assertThat(sender(client).send(device(), "{}")).isEqualTo(expected);

        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().uri().toString()).isEqualTo(device().endpoint());
        assertThat(request.getValue().method()).isEqualTo("POST");
        assertThat(request.getValue().headers().firstValue("Authorization").orElseThrow()).startsWith("vapid t=");
        assertThat(request.getValue().headers().firstValue("Content-Encoding")).hasValue("aes128gcm");
        assertThat(request.getValue().headers().firstValue("TTL")).hasValue("86400");
        assertThat(request.getValue().bodyPublisher().orElseThrow().contentLength()).isPositive();
    }

    @Test
    void 연결에_실패하면_실패로_본다() throws Exception {
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("연결 실패"));

        assertThat(sender(client).send(device(), "{}")).isEqualTo(PushOutcome.FAILED);
    }

    private static WebPushSender sender(HttpClient client) throws Exception {
        KeyPair pair = keyPair();
        return new WebPushSender(publicKey(pair), privateKey(pair), SUBJECT, client);
    }

    private static PushDevice device() throws Exception {
        return new PushDevice("https://web.push.apple.com/token", DEVICE_KEY,
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]));
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> response(int status) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        return response;
    }

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static String publicKey(KeyPair pair) {
        ECPublicKey key = (ECPublicKey) pair.getPublic();
        byte[] point = new byte[65];
        point[0] = 4;
        System.arraycopy(fixed(key.getW().getAffineX()), 0, point, 1, 32);
        System.arraycopy(fixed(key.getW().getAffineY()), 0, point, 33, 32);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(point);
    }

    private static String privateKey(KeyPair pair) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(fixed(((ECPrivateKey) pair.getPrivate()).getS()));
    }

    private static byte[] fixed(BigInteger value) {
        byte[] bytes = value.toByteArray();
        byte[] result = new byte[32];
        int length = Math.min(bytes.length, 32);
        System.arraycopy(bytes, bytes.length - length, result, 32 - length, length);
        return result;
    }
}
