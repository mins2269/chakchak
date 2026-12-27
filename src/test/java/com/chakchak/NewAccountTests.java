package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** 화면에서 가입한 새 계정: 기본 폴더, 모든 화면, 계정이 사라진 세션. */
class NewAccountTests extends IntegrationTest {

    private static final List<String> DEFAULTS = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");
    private static final List<String> PAGES = List.of("/", "/archive", "/archive/unsorted", "/categories",
            "/notifications", "/settings", "/settings/notifications", "/settings/ai", "/settings/home-screen",
            "/welcome", "/search", "/pick", "/organize", "/ai", "/privacy", "/terms");

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired EntityManager entityManager;

    @Test
    void 가입하면_기본_폴더_4개가_생기고_기존_계정의_폴더는_그대로다() throws Exception {
        signUp("first@example.com");
        Long first = userRepository.findByEmail("first@example.com").orElseThrow().getId();
        categoryRepository.delete(categoryRepository.findAllByUserIdOrderById(first).getFirst());

        MockHttpSession session = signUp("second@example.com");

        Long second = userRepository.findByEmail("second@example.com").orElseThrow().getId();
        assertThat(categoryRepository.findAllByUserIdOrderById(second))
                .extracting(Category::getName).containsExactlyElementsOf(DEFAULTS);
        assertThat(categoryRepository.findAllByUserIdOrderById(first))
                .extracting(Category::getName).containsExactlyElementsOf(DEFAULTS.subList(1, 4));
        assertThat(mockMvc.perform(get("/archive").session(session)).andReturn().getResponse().getContentAsString())
                .contains(DEFAULTS);
    }

    @Test
    void 새_계정은_모든_화면이_오류_없이_열린다() throws Exception {
        MockHttpSession session = signUp("new@example.com");
        for (String url : PAGES) {
            int code = mockMvc.perform(get(url).session(session).accept(MediaType.TEXT_HTML))
                    .andReturn().getResponse().getStatus();
            // 고를 사진이 없으면 다른 화면으로 보내는 곳이 있다.
            assertThat(code).as(url).isIn(200, 302);
        }
        mockMvc.perform(get("/settings").session(session).accept(MediaType.TEXT_HTML)).andExpect(status().isOk());
    }

    @Test
    void 계정이_사라진_세션은_500_대신_로그인_화면으로_간다() throws Exception {
        MockHttpSession session = signUp("gone@example.com");
        Long id = userRepository.findByEmail("gone@example.com").orElseThrow().getId();
        categoryRepository.deleteAll(categoryRepository.findAllByUserIdOrderById(id));
        userRepository.deleteById(id);
        entityManager.flush();

        mockMvc.perform(get("/settings").session(session).accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));
    }

    private MockHttpSession signUp(String email) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/signup").with(csrf())
                        .param("email", email).param("password", "password1")
                        .param("storageAgreed", "true"))
                .andExpect(redirectedUrl("/welcome"))
                .andReturn().getRequest().getSession(false);
    }
}
