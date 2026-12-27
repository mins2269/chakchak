package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** 폴더 안의 선택 모드와 상세의 '폴더에서 빼기'·'삭제' */
class FolderSelectionTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;

    private LoginUser me;
    private LoginUser other;
    private Category folder;
    private int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "me@example.com", "me@example.com");
        userService.signUp("sub-" + "other@example.com", "other@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
        other = (LoginUser) userDetailsService.loadUserByUsername("other@example.com");
        folder = folder(me, 0);
    }

    @Test
    void 선택한_사진을_빼면_나중에로_가고_만료일은_남으며_알림_대상에서_빠진다() throws Exception {
        Screenshot first = organized(me, folder);
        Screenshot second = organized(me, folder);
        Screenshot elsewhere = organized(me, folder(me, 1));
        LocalDate expiry = LocalDate.now(Screenshot.ZONE).plusDays(2);
        first.confirmExpiry(expiry);
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/categories/{id}/remove", folder.getId()).with(user(me)).with(csrf())
                        .param("item", first.getId().toString(), elsewhere.getId().toString())
                        .param("removeAck", "1"))
                .andExpect(redirectedUrl("/archive/categories/" + folder.getId()))
                .andExpect(flash().attribute("message", "1장을 '미정리'로 옮겼어요."));

        assertThat(first.isLater()).isTrue();
        assertThat(first.getCategory()).isNull();
        assertThat(first.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(first.getExpiryDate()).isEqualTo(expiry);
        assertThat(first.isAlertListed()).isFalse();
        assertThat(second.getCategory()).isEqualTo(folder);
        // 다른 폴더의 항목은 건드리지 않는다.
        assertThat(elsewhere.getCategory()).isNotNull();
    }

    @Test
    void 선택한_사진을_삭제한다() throws Exception {
        Screenshot first = organized(me, folder);
        Screenshot second = organized(me, folder);
        Screenshot later = organized(me, folder);
        later.moveToLater();
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/categories/{id}/delete-selected", folder.getId()).with(user(me)).with(csrf())
                        .param("item", first.getId().toString(), later.getId().toString()))
                .andExpect(flash().attribute("message", "1장을 삭제했습니다. 사진의 원본은 남아 있어요."));
        assertThat(screenshotRepository.findById(first.getId())).isEmpty();
        assertThat(screenshotRepository.findById(second.getId())).isPresent();
        assertThat(screenshotRepository.findById(later.getId())).isPresent();

        mockMvc.perform(post("/archive/later/delete-selected").with(user(me)).with(csrf())
                        .param("item", later.getId().toString(), second.getId().toString()))
                .andExpect(redirectedUrl("/archive/later"));
        assertThat(screenshotRepository.findById(later.getId())).isEmpty();
        assertThat(screenshotRepository.findById(second.getId())).isPresent();
    }

    @Test
    void 남의_사진이나_남의_폴더면_아무것도_바꾸지_않는다() throws Exception {
        Screenshot mine = organized(me, folder);
        Category theirs = folder(other, 0);
        Screenshot notMine = organized(other, theirs);

        for (String url : new String[] {
                "/archive/categories/" + folder.getId() + "/remove",
                "/archive/categories/" + folder.getId() + "/delete-selected"}) {
            mockMvc.perform(post(url).with(user(me)).with(csrf())
                            .param("item", mine.getId().toString(), notMine.getId().toString()))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(post("/archive/categories/{id}/remove", theirs.getId()).with(user(me)).with(csrf())
                .param("item", notMine.getId().toString())).andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/categories/{id}/delete-selected", theirs.getId()).with(user(me)).with(csrf())
                .param("item", notMine.getId().toString())).andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/later/delete-selected").with(user(me)).with(csrf())
                .param("item", notMine.getId().toString())).andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/screenshots/{id}/remove", notMine.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/screenshots/{id}/remove", mine.getId()).with(user(me)))
                .andExpect(status().isForbidden());

        assertThat(mine.getCategory()).isEqualTo(folder);
        assertThat(notMine.getCategory()).isEqualTo(theirs);
        assertThat(screenshotRepository.findById(mine.getId())).isPresent();
        assertThat(screenshotRepository.findById(notMine.getId())).isPresent();
    }

    @Test
    void 상세는_폴더의_사진에만_빼기를_두고_열어_온_곳으로_돌아간다() throws Exception {
        Screenshot screenshot = organized(me, folder);
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("폴더에서 빼기")))
                .andExpect(content().string(containsString("class=\"btn-text text-danger detail-delete\"")));

        mockMvc.perform(post("/archive/screenshots/{id}/remove", screenshot.getId()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/archive/categories/" + folder.getId()))
                .andExpect(flash().attribute("message", "'미정리'로 옮겼어요."));

        assertThat(screenshot.isLater()).isTrue();
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(not(containsString("폴더에서 빼기"))))
                .andExpect(content().string(containsString("detail-delete")));
        Screenshot searched = organized(me, folder);
        mockMvc.perform(post("/archive/screenshots/{id}/remove", searched.getId()).with(user(me)).with(csrf())
                .param("from", "search")).andExpect(redirectedUrl("/search#return"));
    }

    @Test
    void 폴더는_이동_빼기_삭제를_두고_미정리는_정리와_삭제만_둔다() throws Exception {
        Screenshot screenshot = organized(me, folder);
        mockMvc.perform(get("/archive/categories/{id}", folder.getId()).with(user(me)))
                .andExpect(content().string(containsString("id=\"select-start\"")))
                .andExpect(content().string(containsString("폴더 이동")))
                .andExpect(content().string(containsString("폴더에서 빼기")))
                .andExpect(content().string(containsString("class=\"tabbar\"")));
        screenshot.moveToLater();
        screenshotRepository.flush();
        mockMvc.perform(get("/archive/unsorted").with(user(me)))
                .andExpect(content().string(containsString("id=\"select-start\"")))
                .andExpect(content().string(containsString("id=\"organize-picked\"")))
                .andExpect(content().string(not(containsString("폴더에서 빼기"))));
        mockMvc.perform(get("/archive/categories/{id}", folder.getId()).with(user(me)))
                .andExpect(content().string(not(containsString("id=\"select-start\""))));
    }

    @Test
    void 알림_폴더에서_뺄_때와_삭제할_때는_안내하지_않은_만료일이_있으면_바꾸지_않는다() throws Exception {
        LocalDate today = LocalDate.now(Screenshot.ZONE);
        Screenshot dueToday = organized(me, folder);
        dueToday.confirmExpiry(today);
        Screenshot past = organized(me, folder);
        past.confirmExpiry(today.minusDays(1));
        screenshotRepository.flush();
        assertThat(folder.isAlertEnabled()).isTrue();
        String url = "/archive/categories/" + folder.getId();

        mockMvc.perform(get(url).with(user(me)))
                .andExpect(content().string(containsString("data-alert=\"true\" data-expiry=\"true\"")))
                .andExpect(content().string(containsString("data-alert=\"false\" data-expiry=\"false\"")));
        mockMvc.perform(get("/archive/screenshots/{id}", dueToday.getId()).with(user(me)))
                .andExpect(content().string(containsString("data-sheet-open=\"remove-sheet\"")))
                .andExpect(content().string(containsString("폴더에서 빼면 <b>만료 알림</b>을 받지 못해요.")));
        mockMvc.perform(get("/archive/screenshots/{id}", past.getId()).with(user(me)))
                .andExpect(content().string(not(containsString("<b>만료 알림</b>을 받지 못해요"))));
        mockMvc.perform(get("/archive/screenshots/{id}/delete", dueToday.getId()).with(user(me)))
                .andExpect(content().string(containsString("만료일이 있는 사진이 1장 있어요. 삭제하면 <b>만료 알림</b>도 함께 사라져요.")))
                .andExpect(content().string(containsString("name=\"deleteAck\" value=\"1\"")));

        for (String action : new String[] {"/remove", "/delete-selected"}) {
            mockMvc.perform(post(url + action).with(user(me)).with(csrf())
                            .param("item", dueToday.getId().toString(), past.getId().toString()))
                    .andExpect(redirectedUrl(url))
                    .andExpect(flash().attributeExists("error"));
        }
        mockMvc.perform(post("/archive/screenshots/{id}/remove", dueToday.getId()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/archive/screenshots/" + dueToday.getId()))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/archive/screenshots/{id}/delete", dueToday.getId()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/archive/screenshots/" + dueToday.getId() + "/delete"));
        assertThat(dueToday.getCategory()).isEqualTo(folder);
        assertThat(screenshotRepository.findById(dueToday.getId())).isPresent();
        assertThat(screenshotRepository.findById(past.getId())).isPresent();

        // 지난 만료일만 있으면 경고 없이 진행한다.
        mockMvc.perform(post("/archive/screenshots/{id}/remove", past.getId()).with(user(me)).with(csrf()))
                .andExpect(flash().attribute("message", "'미정리'로 옮겼어요."));
        mockMvc.perform(post(url + "/delete-selected").with(user(me)).with(csrf())
                .param("item", dueToday.getId().toString()).param("deleteAck", "1"));
        assertThat(screenshotRepository.findById(dueToday.getId())).isEmpty();
    }

    @Test
    void 알림이_꺼진_폴더는_빼기에_경고가_없고_삭제에는_있다() throws Exception {
        Category quiet = folder(me, 1);
        assertThat(quiet.isAlertEnabled()).isFalse();
        Screenshot screenshot = organized(me, quiet);
        screenshot.confirmExpiry(LocalDate.now(Screenshot.ZONE).plusDays(3));
        screenshotRepository.flush();

        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(not(containsString("<b>만료 알림</b>을 받지 못해요"))));
        mockMvc.perform(get("/archive/screenshots/{id}/delete", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("삭제하면 <b>만료 알림</b>도 함께 사라져요.")));
        mockMvc.perform(post("/archive/categories/{id}/remove", quiet.getId()).with(user(me)).with(csrf())
                        .param("item", screenshot.getId().toString()))
                .andExpect(flash().attribute("message", "1장을 '미정리'로 옮겼어요."));
        assertThat(screenshot.isLater()).isTrue();
    }

    @Test
    void 보관함은_알림이_켜진_폴더에만_종을_보여준다() throws Exception {
        // 새 계정은 '쿠폰'만 알림이 켜져 있다.
        String page = mockMvc.perform(get("/archive").with(user(me)))
                .andReturn().getResponse().getContentAsString();

        assertThat(page).containsOnlyOnce("aria-label=\"알림 안내\"")
                .contains("data-folder=\"" + folder.getName() + "\"");
        // 종은 폴더를 여는 링크 밖에 있다.
        int bell = page.indexOf("aria-label=\"알림 안내\"");
        assertThat(page.substring(page.lastIndexOf("class=\"folder-tile", bell), bell)).contains("</a>");
        // 안내의 버튼은 알림 편집으로 가고, 저장한 뒤에도 보관함으로 돌아간다.
        assertThat(page).contains("href=\"/settings/notifications?from=archive\"");
        var session = new org.springframework.mock.web.MockHttpSession();
        mockMvc.perform(get("/settings/notifications").param("from", "archive").session(session).with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"보관함으로\"")));
        mockMvc.perform(get("/settings/notifications").session(session).with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"보관함으로\"")))
                .andExpect(content().string(not(containsString("aria-label=\"설정으로\""))));
        folder.disableAlert();
        categoryRepository.flush();
        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(not(containsString("class=\"folder-bell\""))));
    }

    private Category folder(LoginUser owner, int index) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).get(index);
    }

    private Screenshot organized(LoginUser owner, Category category) {
        int number = ++sequence;
        User saved = userRepository.findById(owner.getId()).orElseThrow();
        Screenshot screenshot = Screenshot.upload(saved, "pick-" + number + ".png", "image/png", "pick-" + number,
                null, Instant.now());
        screenshot.organize(category);
        return screenshotRepository.saveAndFlush(screenshot);
    }
}
