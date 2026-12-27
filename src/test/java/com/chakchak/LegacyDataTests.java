package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** 리뉴얼 전에 만든 데이터(태그, '나중에', 제목 없는 사진, 아이콘 없는 폴더)를 새 화면에서 연다. */
class LegacyDataTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired TagRepository tagRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EntityManager entityManager;

    private LoginUser me;
    private Category coupon;
    private Category custom;
    /** 태그와 만료일은 있고 제목·정리 시각은 없는 정리한 사진 */
    private Screenshot organized;
    /** '나중에' 폴더에 있던 사진 */
    private Screenshot later;
    private int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "legacy@example.com", "legacy@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("legacy@example.com");
        User owner = userRepository.findById(me.getId()).orElseThrow();
        coupon = categoryRepository.findAllByUserIdOrderById(me.getId()).getFirst();
        // 아이콘 칸이 비어 있고 이름이 지금 상한(10자)보다 긴 폴더
        custom = categoryRepository.saveAndFlush(Category.create(owner, "제주여행", Instant.now()));
        jdbcTemplate.update("update category set icon = null where user_id = ?", me.getId());
        jdbcTemplate.update("update category set name = '제주도 가족 여행 계획' where id = ?", custom.getId());

        organized = photo(owner);
        organized.organize(coupon);
        organized.describe("예전 메모", List.of(tagRepository.save(Tag.create(owner, "예전태그"))));
        organized.confirmExpiry(LocalDate.now(Screenshot.ZONE).plusDays(2));
        later = photo(owner);
        later.moveToLater();
        screenshotRepository.flush();
        jdbcTemplate.update("update screenshot set organized_at = null where user_id = ?", me.getId());
        entityManager.clear();
    }

    private Screenshot photo(User owner) {
        int number = ++sequence;
        return screenshotRepository.saveAndFlush(Screenshot.upload(owner, "legacy-" + number + ".png", "image/png",
                "legacy-" + number, null, Instant.now()));
    }

    @Test
    void 모든_화면이_열리고_태그는_보이지_않는다() throws Exception {
        for (String url : List.of("/", "/archive", "/archive/categories/" + coupon.getId(),
                "/archive/categories/" + custom.getId(), "/archive/unsorted", "/categories", "/notifications",
                "/settings/notifications", "/search", "/pick", "/organize", "/ai",
                "/organize/done?item=" + organized.getId(),
                "/archive/screenshots/" + organized.getId(), "/archive/screenshots/" + later.getId())) {
            mockMvc.perform(get(url).with(user(me)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("예전태그"))))
                    .andExpect(content().string(not(containsString(">null<"))));
        }
    }

    @Test
    void 아이콘_없는_폴더는_대신할_아이콘으로_보이고_긴_이름도_그대로다() throws Exception {
        assertThat(categoryRepository.findById(coupon.getId()).orElseThrow().iconKey()).isEqualTo("coupon");
        assertThat(categoryRepository.findById(custom.getId()).orElseThrow().iconKey()).isEqualTo("folder");
        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(containsString("class=\"folder-svg\"")))
                .andExpect(content().string(containsString("제주도 가족 여행 계획")));
    }

    @Test
    void 나중에였던_사진은_미정리에_보이고_직접_정리할_수_있다() throws Exception {
        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(containsString("<span id=\"unsorted-count\">1</span>")));
        mockMvc.perform(get("/archive/unsorted").with(user(me)))
                .andExpect(content().string(containsString("/screenshots/" + later.getId() + "/thumbnail")));
        mockMvc.perform(get("/archive/later").with(user(me))).andExpect(redirectedUrl("/archive/unsorted"));

        mockMvc.perform(post("/organize/{id}", later.getId()).with(user(me)).with(csrf())
                        .param("categoryId", custom.getId().toString()).param("title", "새 제목"))
                .andExpect(status().isNoContent());

        Screenshot saved = screenshotRepository.findById(later.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(saved.isLater()).isFalse();
    }

    @Test
    void 제목_없는_사진은_제목_추가로_보이고_메모는_제목_없이_고친다() throws Exception {
        String url = "/archive/screenshots/" + organized.getId();
        mockMvc.perform(get(url).with(user(me)))
                .andExpect(content().string(containsString("제목 추가")))
                .andExpect(content().string(containsString("예전 메모")));
        // 알림 탭은 제목 대신 '폴더 · 촬영일'로 부른다.
        mockMvc.perform(get("/notifications").with(user(me)))
                .andExpect(content().string(containsString(coupon.getName() + " · 촬영일")));

        mockMvc.perform(post(url + "/memo").with(user(me)).with(csrf()).param("memo", "고친 메모"))
                .andExpect(redirectedUrl(url));
        // 폴더를 옮길 때는 제목을 받는다.
        mockMvc.perform(post(url + "/move").with(user(me)).with(csrf()).param("target", custom.getId().toString())
                .param("moveAck", "1"));
        assertThat(screenshotRepository.findById(organized.getId()).orElseThrow().getCategory().getId())
                .isEqualTo(coupon.getId());
        mockMvc.perform(post(url + "/move").with(user(me)).with(csrf()).param("target", custom.getId().toString())
                .param("title", "붙인 제목").param("moveAck", "1"));

        Screenshot saved = screenshotRepository.findById(organized.getId()).orElseThrow();
        assertThat(saved.getCategory().getId()).isEqualTo(custom.getId());
        assertThat(saved.getTitle()).isEqualTo("붙인 제목");
        assertThat(saved.getMemo()).isEqualTo("고친 메모");
        // 화면에서 숨긴 태그는 고쳐도 남는다.
        assertThat(saved.getTags()).extracting(Tag::getName).containsExactly("예전태그");
    }

    @Test
    void 숨긴_태그로도_검색된다() throws Exception {
        mockMvc.perform(post("/search").with(user(me)).with(csrf()).param("q", "예전태그"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/archive/screenshots/" + organized.getId())));
    }
}
