package com.chakchak;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class TabPageTests extends IntegrationTest {

    private static final LoginUser ME = new LoginUser(1L, "me@example.com");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;

    @Test
    void 알림_화면과_설정_화면은_로그인해야_본다() throws Exception {
        for (String url : new String[] {"/notifications", "/settings"}) {
            mockMvc.perform(get(url)).andExpect(redirectedUrl("/login"));
        }
        mockMvc.perform(get("/notifications").with(user(ME))).andExpect(status().isOk())
                .andExpect(content().string(containsString("<h1 class=\"title\">알림</h1>")))
                .andExpect(content().string(containsString("class=\"top-fill\"")));
        userService.signUp("sub-" + "tab@example.com", "tab@example.com");
        mockMvc.perform(get("/settings").with(user(userDetailsService.loadUserByUsername("tab@example.com")))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("href=\"/categories\""))))
                .andExpect(content().string(containsString("href=\"/settings/notifications?from=settings\"")))
                .andExpect(content().string(containsString("action=\"/logout\"")))
                .andExpect(content().string(containsString("name=\"pushEndpoint\"")));
    }

    @Test
    void 공통_스타일은_로그인_없이_읽는다() throws Exception {
        for (String name : new String[] {"tokens", "base", "components", "pages", "motion"}) {
            mockMvc.perform(get("/css/" + name + ".css")).andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/css"));
        }
    }
}
