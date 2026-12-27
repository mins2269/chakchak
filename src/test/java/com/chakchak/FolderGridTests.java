package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.ScreenshotItem;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.UserService;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class FolderGridTests extends IntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-03T03:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired ArchiveService archiveService;

    private LoginUser me;
    private int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "me@example.com", "me@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
    }

    @Test
    void 폴더_안은_최근에_찍은_것부터_보여준다() {
        Category category = category();
        Screenshot middle = upload("2026-11-10T03:00:00Z", 1);
        Screenshot newest = upload("2026-11-20T03:00:00Z", 2);
        Screenshot oldest = upload("2026-10-01T03:00:00Z", 3);
        // 촬영일 정보가 없으면 올린 날이다.
        Screenshot noTime = upload(null, 4);
        for (Screenshot screenshot : new Screenshot[] {middle, newest, oldest, noTime}) {
            screenshot.organize(category);
        }

        assertThat(archiveService.category(me.getId(), category.getId()).items())
                .extracting(ScreenshotItem::id)
                .containsExactly(noTime.getId(), newest.getId(), middle.getId(), oldest.getId());
    }

    @Test
    void 폴더와_나중에는_날짜_글자_없는_사진_격자다() throws Exception {
        Category category = category();
        Screenshot organized = upload(null, 1);
        organized.organize(category);
        Screenshot later = upload(null, 2);
        later.moveToLater();
        screenshotRepository.flush();

        mockMvc.perform(get("/archive/categories/{id}", category.getId()).with(user(me)))
                .andExpect(content().string(containsString("class=\"shots\"")))
                .andExpect(content().string(containsString("href=\"/archive/screenshots/" + organized.getId() + "\"")))
                .andExpect(content().string(not(containsString(">촬영일"))))
                .andExpect(content().string(not(containsString("sort-sheet"))));
        // '나중에'는 '미정리'에 합쳤다. 사진 한 장을 누르면 정리 화면이 열린다.
        mockMvc.perform(get("/archive/later").with(user(me)))
                .andExpect(redirectedUrl("/archive/unsorted"));
        mockMvc.perform(get("/archive/unsorted").with(user(me)))
                .andExpect(content().string(containsString("class=\"tabbar\"")))
                .andExpect(content().string(containsString("class=\"shots\"")))
                .andExpect(content().string(containsString("href=\"/organize?pick=" + later.getId() + "&amp;from=unsorted\"")))
                .andExpect(content().string(containsString("1장 모두 정리하기")));
    }

    private Screenshot upload(String takenAt, int order) {
        int number = ++sequence;
        User saved = userRepository.findById(me.getId()).orElseThrow();
        Long millis = takenAt == null ? null : Instant.parse(takenAt).toEpochMilli();
        return screenshotRepository.saveAndFlush(Screenshot.upload(saved, "grid-" + number + ".png", "image/png",
                "grid-" + number, millis, NOW.plusSeconds(order)));
    }

    private Category category() {
        return categoryRepository.findAllByUserIdOrderById(me.getId()).getFirst();
    }
}
