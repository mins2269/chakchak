package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.PushDevice;
import com.chakchak.push.PushOutcome;
import com.chakchak.repository.PushSubscriptionRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class PushFlowTests extends IntegrationTest {

    private static final String PHONE = "https://web.push.apple.com/phone-token";
    private static final String LAPTOP = "https://fcm.googleapis.com/fcm/send/laptop-token";
    private static final String P256DH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]);
    private static final String AUTH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]);

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired PushSubscriptionRepository subscriptionRepository;

    private LoginUser me;
    private LoginUser other;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
        when(pushSender.isConfigured()).thenReturn(true);
        when(pushSender.publicKey()).thenReturn("public-key");
        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.SENT);
    }

    @Test
    void 홈_화면_추가에_필요한_파일은_로그인_없이_읽는다() throws Exception {
        mockMvc.perform(get("/manifest.json")).andExpect(status().isOk())
                .andExpect(content().contentType("application/json"));
        mockMvc.perform(get("/sw.js")).andExpect(status().isOk());
        for (String icon : new String[] {"icon-192-v4", "icon-512-v4", "icon-maskable-512-v4", "apple-touch-icon-v4", "favicon-32-v4"}) {
            mockMvc.perform(get("/icons/" + icon + ".png")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/settings/notifications")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 알림_화면은_공개키와_본인의_기기_수를_보여준다() throws Exception {
        subscribe(other, LAPTOP).andExpect(status().isNoContent());

        mockMvc.perform(get("/push").with(user(me))).andExpect(redirectedUrl("/settings/notifications"));
        mockMvc.perform(get("/settings/notifications").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-public-key=\"public-key\"")))
                .andExpect(content().string(containsString(">0</span>대")))
                .andExpect(content().string(not(containsString("새로고침하면"))));
    }

    @Test
    void 기기_상태는_본인의_구독만_알려준다() throws Exception {
        subscribe(other, LAPTOP).andExpect(status().isNoContent());
        state(me, "{}").andExpect(jsonPath("$.registered").value(false)).andExpect(jsonPath("$.deviceCount").value(0));
        state(me, "{\"endpoint\":\"" + LAPTOP + "\"}").andExpect(jsonPath("$.registered").value(false));

        subscribe(me, PHONE).andExpect(status().isNoContent());

        state(me, "{\"endpoint\":\"" + PHONE + "\"}")
                .andExpect(jsonPath("$.registered").value(true)).andExpect(jsonPath("$.deviceCount").value(1));
        mockMvc.perform(post("/push/status").with(user(me))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    private ResultActions state(LoginUser loginUser, String body) throws Exception {
        return mockMvc.perform(post("/push/status").with(user(loginUser)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    @Test
    void 같은_기기를_다시_구독하면_한_행이고_다른_계정이_구독하면_옮긴다() throws Exception {
        subscribe(me, PHONE).andExpect(status().isNoContent());
        subscribe(me, PHONE).andExpect(status().isNoContent());
        assertThat(count(me)).isEqualTo(1);

        subscribe(other, PHONE).andExpect(status().isNoContent());

        assertThat(count(me)).isZero();
        assertThat(count(other)).isEqualTo(1);
        assertThat(subscriptionRepository.count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://web.push.apple.com/token",
            "https://localhost/token",
            "https://169.254.169.254/latest/meta-data",
            "https://web.push.apple.com.example.com/token",
            "https://evilpush.apple.com/token",
            "https://web.push.apple.com:8080/token",
            "https://web.push.apple.com@10.0.0.1/token",
            "not a url"
    })
    void 푸시_서비스가_아닌_주소는_받지_않는다(String endpoint) throws Exception {
        subscribe(me, endpoint).andExpect(status().isBadRequest());
        assertThat(subscriptionRepository.count()).isZero();
    }

    @Test
    void CSRF_토큰이_없으면_구독과_발송을_거절한다() throws Exception {
        mockMvc.perform(post("/push/subscriptions").with(user(me))
                        .contentType(MediaType.APPLICATION_JSON).content(json(PHONE)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/push/test").with(user(me))).andExpect(status().isForbidden());
    }

    @Test
    void 시험_알림은_본인_기기에만_보내고_만료된_구독은_지운다() throws Exception {
        subscribe(me, PHONE);
        subscribe(me, LAPTOP);
        subscribe(other, "https://updates.push.services.mozilla.com/wpush/v2/other");
        when(pushSender.send(eq(new PushDevice(LAPTOP, P256DH, AUTH)), anyString())).thenReturn(PushOutcome.EXPIRED);

        mockMvc.perform(post("/push/test").with(user(me)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(1))
                .andExpect(jsonPath("$.expired").value(1))
                .andExpect(jsonPath("$.failed").value(0));

        verify(pushSender, times(2)).send(any(), anyString());
        assertThat(count(me)).isEqualTo(1);
        assertThat(count(other)).isEqualTo(1);
    }

    @Test
    void 보내지_못한_구독은_남긴다() throws Exception {
        subscribe(me, PHONE);
        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.FAILED);

        mockMvc.perform(post("/push/test").with(user(me)).with(csrf()))
                .andExpect(jsonPath("$.failed").value(1));

        assertThat(count(me)).isEqualTo(1);
    }

    @Test
    void 서버에_키가_없으면_보내지_않는다() throws Exception {
        when(pushSender.isConfigured()).thenReturn(false);

        mockMvc.perform(post("/push/test").with(user(me)).with(csrf()))
                .andExpect(status().isServiceUnavailable());

        verify(pushSender, never()).send(any(), anyString());
    }

    @Test
    void 로그아웃하면_현재_기기의_구독만_지운다() throws Exception {
        subscribe(me, PHONE);
        subscribe(me, LAPTOP);

        mockMvc.perform(post("/logout").with(user(me)).with(csrf()).param("pushEndpoint", PHONE))
                .andExpect(redirectedUrl("/login?logout"));

        assertThat(subscriptionRepository.findByEndpointHash(PushDevice.hashOf(PHONE))).isEmpty();
        assertThat(subscriptionRepository.findByEndpointHash(PushDevice.hashOf(LAPTOP))).isPresent();
    }

    @Test
    void 로그아웃으로_다른_사람의_구독은_지우지_못한다() throws Exception {
        subscribe(other, PHONE);

        mockMvc.perform(post("/logout").with(user(me)).with(csrf()).param("pushEndpoint", PHONE))
                .andExpect(redirectedUrl("/login?logout"));

        assertThat(count(other)).isEqualTo(1);
    }

    @Test
    void 로그아웃_없이_계정을_바꾼_기기의_이전_구독은_지우고_옮기지_않는다() throws Exception {
        subscribe(me, PHONE);
        subscribe(me, LAPTOP);

        // 같은 기기(PHONE)에서 다른 계정이 로그인해 홈을 연다.
        checkDevice(other, PHONE).andExpect(status().isNoContent());

        assertThat(subscriptionRepository.findByEndpointHash(PushDevice.hashOf(PHONE))).isEmpty();
        assertThat(count(other)).isZero();
        // 이전 계정의 다른 기기는 그대로이고, 시험 알림도 그 기기에만 간다.
        assertThat(count(me)).isEqualTo(1);
        mockMvc.perform(post("/push/test").with(user(me)).with(csrf())).andExpect(jsonPath("$.sent").value(1));
        verify(pushSender, never()).send(eq(new PushDevice(PHONE, P256DH, AUTH)), anyString());
    }

    @Test
    void 본인의_구독과_모르는_주소는_확인해도_바뀌지_않는다() throws Exception {
        subscribe(me, PHONE);
        subscribe(other, LAPTOP);

        checkDevice(me, PHONE).andExpect(status().isNoContent());
        checkDevice(me, "https://web.push.apple.com/unknown").andExpect(status().isNoContent());

        assertThat(count(me)).isEqualTo(1);
        assertThat(count(other)).isEqualTo(1);
    }

    @Test
    void 기기_확인은_로그인과_CSRF와_주소가_필요하다() throws Exception {
        subscribe(me, PHONE);

        mockMvc.perform(post("/push/device-check").with(user(other))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + PHONE + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/push/device-check").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + PHONE + "\"}"))
                .andExpect(redirectedUrl("/login"));
        checkDevice(other, "").andExpect(status().isBadRequest());
        checkDevice(other, "https://web.push.apple.com/" + "a".repeat(2048)).andExpect(status().isBadRequest());

        assertThat(count(me)).isEqualTo(1);
    }

    @Test
    void 홈과_가입_직후_화면이_기기를_확인한다() throws Exception {
        for (String page : new String[] {"/", "/welcome"}) {
            mockMvc.perform(get(page).with(user(me)))
                    .andExpect(content().string(containsString("/js/device-check")));
        }
        mockMvc.perform(get("/")).andExpect(content().string(org.hamcrest.Matchers.not(containsString("/js/device-check"))));
        mockMvc.perform(get("/login")).andExpect(content().string(org.hamcrest.Matchers.not(containsString("/js/device-check"))));
    }

    private ResultActions checkDevice(LoginUser loginUser, String endpoint) throws Exception {
        return mockMvc.perform(post("/push/device-check").with(user(loginUser)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + endpoint + "\"}"));
    }

    private ResultActions subscribe(LoginUser loginUser, String endpoint) throws Exception {
        return mockMvc.perform(post("/push/subscriptions").with(user(loginUser)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json(endpoint)));
    }

    private static String json(String endpoint) {
        return "{\"endpoint\":\"%s\",\"p256dh\":\"%s\",\"auth\":\"%s\"}".formatted(endpoint, P256DH, AUTH);
    }

    private long count(LoginUser loginUser) {
        return subscriptionRepository.countByUserId(loginUser.getId());
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        var saved = userRepository.findByEmail(email).orElseThrow();
        return new LoginUser(saved.getId(), saved.getEmail(), saved.getPasswordHash());
    }
}
