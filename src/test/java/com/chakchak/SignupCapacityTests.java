package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AccountDeletionService;
import com.chakchak.service.SignupFullException;
import com.chakchak.service.UserService;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** 가입 인원 상한(app.signup.max-users) */
class SignupCapacityTests extends IntegrationTest {

    private static final String NOTICE = "지금은 테스트 기간이라 <b>가입 인원이 가득</b> 찼어요.";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired AccountDeletionService accountDeletionService;

    @AfterEach
    void restoreLimit() {
        limit(100000);
    }

    @Test
    void 설정_파일의_기본_상한은_20명이다() throws IOException {
        // 시험용 설정이 덮어쓰기 전의 main 설정 파일. jar 안의 파일과 같다.
        var main = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertThat(main.getProperty("app.signup.max-users")).isEqualTo("20");
    }

    @Test
    void 한도_직전까지는_가입하고_한도에서는_거절하며_탈퇴하면_다시_가입한다() {
        long before = userRepository.count();
        limit((int) before + 1);

        userService.signUp("sub-" + "last@example.com", "last@example.com");

        assertThat(userRepository.count()).isEqualTo(before + 1);
        assertThatThrownBy(() -> userService.signUp("sub-over@example.com", "over@example.com"))
                .isInstanceOf(SignupFullException.class);
        assertThat(userRepository.existsByEmail("over@example.com")).isFalse();

        LoginUser last = (LoginUser) userDetailsService.loadUserByUsername("last@example.com");
        accountDeletionService.delete(last.getId());
        userService.signUp("sub-" + "again@example.com", "again@example.com");

        assertThat(userRepository.existsByEmail("again@example.com")).isTrue();
    }

    @Test
    void 스무_명까지_가입하고_스물한_번째는_거절한다() throws Exception {
        assertThat(userRepository.count()).isZero();
        limit(20);
        for (int i = 1; i <= 20; i++) {
            userService.signUp("sub-" + i, "user" + i + "@example.com");
        }
        MockHttpSession session = (MockHttpSession) googleSignIn("user21@example.com", true, new MockHttpSession())
                .getRequest().getSession(false);

        for (var request : new org.springframework.test.web.servlet.RequestBuilder[] {
                get("/join").session(session),
                post("/join").with(csrf()).session(session).param("storageAgreed", "true")}) {
            mockMvc.perform(request)
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(NOTICE)))
                    .andExpect(content().string(containsString("class=\"btn btn-mid\" href=\"/login\"")))
                    .andExpect(content().string(not(containsString("가입하기"))));
        }
        assertThat(userRepository.count()).isEqualTo(20);
        assertThat(userRepository.existsByEmail("user21@example.com")).isFalse();
        mockMvc.perform(get("/login")).andExpect(content().string(not(containsString(NOTICE))));
        // 가득 차도 가입한 사람은 로그인한다. (시험에서 직접 만든 계정의 구글 번호)
        MockHttpSession existing = new MockHttpSession();
        mockMvc.perform(post("/auth/google").with(csrf()).session(existing));
        assertThat(returnFromGoogle("sub-1", "user1@example.com", existing).getResponse().getRedirectedUrl())
                .isEqualTo("/");
    }

    private void limit(int value) {
        ReflectionTestUtils.setField(AopTestUtils.<UserService>getUltimateTargetObject(userService), "maxUsers", value);
    }
}
