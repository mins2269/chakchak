package com.chakchak;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class PolicyPageTests extends IntegrationTest {

    private static final LoginUser ME = new LoginUser(1L, "me@example.com");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;

    @Test
    void 방침과_약관은_로그인_없이_읽고_로그인_화면으로_돌아간다() throws Exception {
        mockMvc.perform(get("/privacy")).andExpect(status().isOk())
                .andExpect(content().string(containsString("시연용 초안")))
                .andExpect(content().string(containsString("Google Gemini API")))
                .andExpect(content().string(containsString("Google 제품 개선에 쓰일 수 있어요")))
                .andExpect(content().string(containsString("href=\"/login\"")));
        mockMvc.perform(get("/terms")).andExpect(status().isOk())
                .andExpect(content().string(containsString("알림은 보조 수단이에요")));
        mockMvc.perform(get("/login"))
                .andExpect(content().string(containsString("href=\"/privacy\"")))
                .andExpect(content().string(containsString("href=\"/terms\"")));
    }

    @Test
    void 로그인하면_설정에서_열고_설정으로_돌아간다() throws Exception {
        userService.signUp("sub-" + "policy@example.com", "policy@example.com");
        mockMvc.perform(get("/settings").with(user(userDetailsService.loadUserByUsername("policy@example.com"))))
                .andExpect(content().string(containsString("href=\"/privacy\"")))
                .andExpect(content().string(containsString("href=\"/terms\"")));
        mockMvc.perform(get("/terms").with(user(ME)))
                .andExpect(content().string(containsString("href=\"/settings\"")));
    }

    @Test
    void 탭바는_로그인한_사람에게만_보인다() throws Exception {
        for (String url : new String[] {"/privacy", "/terms"}) {
            mockMvc.perform(get(url)).andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("class=\"tabbar\""))));
            mockMvc.perform(get(url).param("from", "landing"))
                    .andExpect(content().string(not(containsString("class=\"tabbar\""))));
            mockMvc.perform(get(url).with(user(ME))).andExpect(status().isOk())
                    .andExpect(content().string(containsString("class=\"tabbar\"")));
        }
    }
}
