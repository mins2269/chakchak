package com.chakchak;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import com.chakchak.repository.UserRepository;
import com.chakchak.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class AttemptLimitFlowTests extends IntegrationTest {

    private static final String EMAIL = "limit@example.com";
    private static final String PASSWORD = "password1";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;

    @BeforeEach
    void signUp() {
        userService.signUp(EMAIL, PASSWORD);
    }

    @Test
    void 다섯_번_실패하면_맞는_비밀번호도_막는다() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(login(EMAIL, "wrong-password1")).andExpect(redirectedUrl("/login?error"));
        }

        mockMvc.perform(login(EMAIL, PASSWORD))
                .andExpect(redirectedUrl("/login?blocked"))
                .andExpect(unauthenticated());
        // 다른 IP의 같은 계정은 막지 않는다.
        mockMvc.perform(login(EMAIL, PASSWORD).with(from("203.0.113.9")))
                .andExpect(redirectedUrl("/"))
                .andExpect(authenticated());
    }

    @Test
    void 이메일_표기를_바꿔도_같은_계정으로_센다() throws Exception {
        String[] variants = {EMAIL, " LIMIT@example.com ", "límit@example.com", "\u0001" + EMAIL, "limit@exámple.com"};
        for (String variant : variants) {
            mockMvc.perform(login(variant, "wrong-password1")).andExpect(redirectedUrl("/login?error"));
        }

        mockMvc.perform(login(EMAIL, PASSWORD)).andExpect(redirectedUrl("/login?blocked"));
    }

    @Test
    void 성공하면_실패_횟수를_지운다() throws Exception {
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 4; i++) {
                mockMvc.perform(login(EMAIL, "wrong-password1")).andExpect(redirectedUrl("/login?error"));
            }
            mockMvc.perform(login(EMAIL, PASSWORD)).andExpect(redirectedUrl("/"));
        }
    }

    @Test
    void 가입은_실패를_포함해_IP마다_10번까지_받는다() throws Exception {
        for (int i = 0; i < 10; i++) {
            // 이미 가입한 이메일이라 실패한다.
            mockMvc.perform(signup(EMAIL));
        }

        mockMvc.perform(signup("new@example.com")).andExpect(redirectedUrl("/signup?blocked"));
        org.assertj.core.api.Assertions.assertThat(userRepository.existsByEmail("new@example.com")).isFalse();

        mockMvc.perform(signup("new@example.com").with(from("203.0.113.9"))).andExpect(redirectedUrl("/welcome"));
    }

    private static MockHttpServletRequestBuilder login(String email, String password) {
        return post("/login").with(csrf()).param("email", email).param("password", password);
    }

    private static MockHttpServletRequestBuilder signup(String email) {
        return post("/signup").with(csrf())
                .param("email", email).param("password", PASSWORD).param("storageAgreed", "on");
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
