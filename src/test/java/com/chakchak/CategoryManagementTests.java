package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.dto.CategoryResponse;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.UserService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class CategoryManagementTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired CategoryService categoryService;

    LoginUser me;
    LoginUser other;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 목록과_안내를_보여준다() throws Exception {
        mockMvc.perform(get("/categories").with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("폴더를 눌러 <b>이름, 아이콘, 알림</b>을 바꾸거나 <b>삭제</b>해요.")))
                .andExpect(content().string(containsString("맛집·장소")));
    }

    @Test
    void 앞뒤_공백을_지우고_추가한다() throws Exception {
        add(me, "  여행  ").andExpect(redirectedUrl("/categories"));

        assertThat(names(me)).hasSize(5).contains("여행");
        assertThat(names(other)).doesNotContain("여행");
    }

    @Test
    void 이모지를_포함해_10자까지_추가한다() throws Exception {
        String name = "😀".repeat(10);

        add(me, name).andExpect(flash().attributeCount(0));

        assertThat(names(me)).contains(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "가나다라마바사아자차카타파하가나다라마바사아자차카타파하가나다",
            "나중에", " 분류 없음 ", "해당 없음"})
    void 규칙에_맞지_않는_이름은_추가와_변경을_거절한다(String name) throws Exception {
        add(me, name).andExpect(redirectedUrl("/categories")).andExpect(flash().attributeExists("error"));
        rename(me, first(me).id(), name).andExpect(flash().attributeExists("error"));

        assertThat(names(me)).containsExactly("쿠폰", "일정·신청", "공부", "맛집·장소");
    }

    @Test
    void 대소문자만_다른_이름도_중복이다() throws Exception {
        add(me, "Travel");

        add(me, "travel").andExpect(flash().attribute("error", "이미 있는 폴더 이름입니다."));
        rename(me, first(me).id(), "TRAVEL").andExpect(flash().attributeExists("error"));

        assertThat(names(me)).containsExactly("쿠폰", "일정·신청", "공부", "맛집·장소", "Travel");
    }

    @Test
    void 기본_카테고리_이름을_바꾸고_자기_이름의_대소문자도_바꾼다() throws Exception {
        Long id = first(me).id();

        rename(me, id, "travel").andExpect(flash().attributeCount(0));
        rename(me, id, "Travel").andExpect(flash().attributeCount(0));

        assertThat(names(me)).startsWith("Travel").doesNotContain("쿠폰");
        assertThat(names(other)).startsWith("쿠폰");
    }

    @Test
    void 삭제는_확인_화면을_거치며_조회만으로는_지우지_않는다() throws Exception {
        Long id = first(me).id();

        mockMvc.perform(get("/categories/{id}/delete", id).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("'나중에'로 옮겨집니다")));
        assertThat(names(me)).contains("쿠폰");

        mockMvc.perform(post("/categories/{id}/delete", id).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/categories"));
        assertThat(names(me)).containsExactly("일정·신청", "공부", "맛집·장소");
        assertThat(names(other)).contains("쿠폰");
    }

    @Test
    void 남의_카테고리는_보거나_바꾸거나_지울_수_없다() throws Exception {
        Long id = first(me).id();

        mockMvc.perform(get("/categories/{id}/delete", id).with(user(other))).andExpect(status().isNotFound());
        rename(other, id, "가로채기").andExpect(status().isNotFound());
        mockMvc.perform(post("/categories/{id}/delete", id).with(user(other)).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(names(me)).startsWith("쿠폰");
    }

    @Test
    void CSRF_토큰이_없으면_거절한다() throws Exception {
        Long id = first(me).id();

        mockMvc.perform(post("/categories").with(user(me)).param("name", "여행")).andExpect(status().isForbidden());
        mockMvc.perform(post("/categories/{id}/delete", id).with(user(me))).andExpect(status().isForbidden());

        assertThat(names(me)).hasSize(4);
    }

    private ResultActions add(LoginUser loginUser, String name) throws Exception {
        return mockMvc.perform(post("/categories").with(user(loginUser)).with(csrf()).param("name", name));
    }

    private ResultActions rename(LoginUser loginUser, Long id, String name) throws Exception {
        return mockMvc.perform(post("/categories/{id}/rename", id)
                .with(user(loginUser)).with(csrf()).param("name", name));
    }

    private CategoryResponse first(LoginUser loginUser) {
        return categoryService.findMine(loginUser.getId()).getFirst();
    }

    private List<String> names(LoginUser loginUser) {
        return categoryService.findMine(loginUser.getId()).stream().map(CategoryResponse::name).toList();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
