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
    void 설정_파일의_기본_상한은_5명이다() throws IOException {
        // 시험용 설정이 덮어쓰기 전의 main 설정 파일. jar 안의 파일과 같다.
        var main = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertThat(main.getProperty("app.signup.max-users")).isEqualTo("5");
    }

    @Test
    void 한도_직전까지는_가입하고_한도에서는_거절하며_탈퇴하면_다시_가입한다() {
        long before = userRepository.count();
        limit((int) before + 1);

        userService.signUp("last@example.com", "password1");

        assertThat(userRepository.count()).isEqualTo(before + 1);
        assertThatThrownBy(() -> userService.signUp("over@example.com", "password1"))
                .isInstanceOf(SignupFullException.class);
        assertThat(userRepository.existsByEmail("over@example.com")).isFalse();

        LoginUser last = (LoginUser) userDetailsService.loadUserByUsername("last@example.com");
        accountDeletionService.delete(last.getId(), "password1");
        userService.signUp("again@example.com", "password1");

        assertThat(userRepository.existsByEmail("again@example.com")).isTrue();
    }

    @Test
    void 가득_차면_가입_화면과_가입_요청이_같은_안내와_로그인_길을_보여준다() throws Exception {
        mockMvc.perform(get("/signup"))
                .andExpect(content().string(not(containsString(NOTICE))))
                .andExpect(content().string(containsString("가입하기")));
        limit((int) userRepository.count());

        for (var request : new org.springframework.test.web.servlet.RequestBuilder[] {
                get("/signup"),
                post("/signup").with(csrf()).param("email", "over@example.com")
                        .param("password", "password1").param("storageAgreed", "true"),
                post("/signup").with(csrf()).param("email", "wrong")}) {
            mockMvc.perform(request)
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(NOTICE)))
                    .andExpect(content().string(containsString("class=\"btn btn-mid\" href=\"/login\"")))
                    .andExpect(content().string(not(containsString("가입하기"))));
        }
        assertThat(userRepository.existsByEmail("over@example.com")).isFalse();
        mockMvc.perform(get("/login")).andExpect(content().string(not(containsString(NOTICE))));
    }

    private void limit(int value) {
        ReflectionTestUtils.setField(AopTestUtils.<UserService>getUltimateTargetObject(userService), "maxUsers", value);
    }
}
