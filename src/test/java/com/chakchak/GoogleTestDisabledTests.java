package com.chakchak;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.security.LoginUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** 구글 키가 비어 있으면 시험 화면은 없다. */
@TestPropertySource(properties = {"app.google.client-id=", "app.google.client-secret="})
class GoogleTestDisabledTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;

    @Test
    void 키가_없으면_시험_화면이_없다() throws Exception {
        LoginUser loginUser = new LoginUser(1L, "me@example.com", "x");
        mockMvc.perform(get("/google-test").with(user(loginUser))).andExpect(status().isNotFound());
        mockMvc.perform(get("/google-test")).andExpect(status().is3xxRedirection());
    }
}
