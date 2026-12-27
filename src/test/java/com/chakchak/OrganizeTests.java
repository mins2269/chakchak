package com.chakchak;

import com.chakchak.analysis.UserAiQuota;
import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import java.util.ArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 정리 화면의 저장, 여러 장 이동·삭제, 폴더 창. 새 요청은 모두 본인의 사진과 폴더만 바꾼다. */
class OrganizeTests extends IntegrationTest {

    @Autowired UserAiQuota userAiQuota;
    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired TagRepository tagRepository;

    private LoginUser me;
    private LoginUser other;
    private Category coupon;
    private Category study;
    private Category theirs;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "me@example.com", "me@example.com");
        userService.signUp("sub-" + "other@example.com", "other@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
        other = (LoginUser) userDetailsService.loadUserByUsername("other@example.com");
        coupon = folder(me, "쿠폰");
        study = folder(me, "공부");
        theirs = folder(other, "쿠폰");
    }

    @Test
    void 완료하면_폴더_제목_메모_만료일을_바로_저장한다() throws Exception {
        Screenshot photo = upload(me);
        LocalDate expiry = LocalDate.now(Screenshot.ZONE).plusDays(5);

        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf())
                        .param("categoryId", coupon.getId().toString())
                        .param("title", " 치킨 쿠폰 ").param("memo", "이번 주에 쓰기")
                        .param("expiryDate", expiry.toString()))
                .andExpect(status().isNoContent());

        assertThat(photo.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(photo.getCategory()).isEqualTo(coupon);
        assertThat(photo.getTitle()).isEqualTo("치킨 쿠폰");
        assertThat(photo.getMemo()).isEqualTo("이번 주에 쓰기");
        assertThat(photo.getExpiryStatus()).isEqualTo(ExpiryStatus.CONFIRMED);
        assertThat(photo.getExpiryDate()).isEqualTo(expiry);
        assertThat(photo.getOrganizedAt()).isNotNull();

        // 되돌아가 날짜를 지우면 다시 '확인 필요'가 된다.
        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf())
                        .param("categoryId", coupon.getId().toString()).param("title", "치킨 쿠폰")
                        .param("expiryDate", ""))
                .andExpect(status().isNoContent());
        assertThat(photo.getExpiryStatus()).isEqualTo(ExpiryStatus.UNCONFIRMED);
        assertThat(photo.getMemo()).isNull();
    }

    @Test
    void 알림이_꺼진_폴더에서는_만료일을_바꾸지_않는다() throws Exception {
        Screenshot photo = upload(me);

        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf())
                        .param("categoryId", study.getId().toString()).param("title", "노트")
                        .param("expiryDate", "2030-01-01"))
                .andExpect(status().isNoContent());

        assertThat(photo.getExpiryStatus()).isEqualTo(ExpiryStatus.UNCONFIRMED);
    }

    @Test
    void 저장해_둔_태그는_지우지_않는다() throws Exception {
        Screenshot photo = upload(me);
        Tag tag = tagRepository.saveAndFlush(Tag.create(userRepository.findById(me.getId()).orElseThrow(), "여행"));
        photo.describe("옛 메모", List.of(tag));
        screenshotRepository.flush();

        mockMvc.perform(post("/organize/{id}/later", photo.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf())
                        .param("categoryId", study.getId().toString()).param("title", "노트"))
                .andExpect(status().isNoContent());

        assertThat(photo.getTags()).containsExactly(tag);
    }

    @Test
    void 폴더나_제목이_없으면_저장하지_않는다() throws Exception {
        Screenshot photo = upload(me);

        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf()).param("title", "제목"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("폴더를 골라 주세요."));
        mockMvc.perform(post("/organize/{id}", photo.getId()).with(user(me)).with(csrf())
                        .param("categoryId", study.getId().toString()).param("title", "  "))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("제목을 넣어 주세요."));

        assertThat(photo.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    @Test
    void 완료한_뒤_나중에를_누르면_미정리로_돌아간다() throws Exception {
        Screenshot photo = upload(me);
        photo.organize(study);
        screenshotRepository.flush();

        mockMvc.perform(post("/organize/{id}/later", photo.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(photo.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(photo.getCategory()).isNull();
    }

    @Test
    void 남의_사진과_남의_폴더는_정리할_수_없다() throws Exception {
        Screenshot mine = upload(me);
        Screenshot notMine = upload(other);

        mockMvc.perform(post("/organize/{id}", notMine.getId()).with(user(me)).with(csrf())
                        .param("categoryId", study.getId().toString()).param("title", "x"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/organize/{id}", mine.getId()).with(user(me)).with(csrf())
                        .param("categoryId", theirs.getId().toString()).param("title", "x"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/organize/{id}/later", notMine.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/organize/{id}/delete", notMine.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(mine.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(notMine.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshotRepository.findById(notMine.getId())).isPresent();
    }

    @Test
    void 로그인과_CSRF_없이는_바꿀_수_없다() throws Exception {
        Screenshot photo = upload(me);

        mockMvc.perform(post("/organize/{id}/delete", photo.getId()).with(user(me))).andExpect(status().isForbidden());
        mockMvc.perform(post("/organize/{id}/delete", photo.getId()).with(csrf())).andExpect(status().is3xxRedirection());

        assertThat(screenshotRepository.findById(photo.getId())).isPresent();
    }

    @Test
    void 정리_화면에서_지울_때_경고하지_않은_만료일이_있으면_거절한다() throws Exception {
        Screenshot photo = upload(me);
        photo.organize(coupon);
        photo.confirmExpiry(LocalDate.now(Screenshot.ZONE).plusDays(2));
        screenshotRepository.flush();

        mockMvc.perform(post("/organize/{id}/delete", photo.getId()).with(user(me)).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(screenshotRepository.findById(photo.getId())).isPresent();

        mockMvc.perform(post("/organize/{id}/delete", photo.getId()).with(user(me)).with(csrf())
                        .param("deleteAck", "1"))
                .andExpect(status().isNoContent());
        assertThat(screenshotRepository.findById(photo.getId())).isEmpty();
    }

    @Test
    void 여러_장을_다른_폴더로_옮긴다() throws Exception {
        Screenshot first = upload(me);
        Screenshot elsewhere = upload(me);
        first.organize(study);
        elsewhere.organize(coupon);
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/categories/{id}/move", study.getId()).with(user(me)).with(csrf())
                        .param("item", first.getId().toString(), elsewhere.getId().toString())
                        .param("target", folder(me, "맛집·장소").getId().toString()))
                .andExpect(redirectedUrl("/archive/categories/" + study.getId()));

        assertThat(first.getCategory().getName()).isEqualTo("맛집·장소");
        assertThat(elsewhere.getCategory()).isEqualTo(coupon);
    }

    @Test
    void 만료일이_있는_사진을_알림이_꺼진_폴더로_옮기려면_안내를_거쳐야_한다() throws Exception {
        Screenshot photo = upload(me);
        photo.organize(coupon);
        photo.confirmExpiry(LocalDate.now(Screenshot.ZONE).plusDays(2));
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/categories/{id}/move", coupon.getId()).with(user(me)).with(csrf())
                        .param("item", photo.getId().toString()).param("target", study.getId().toString()))
                .andExpect(flash().attributeExists("error"));
        assertThat(photo.getCategory()).isEqualTo(coupon);

        mockMvc.perform(post("/archive/categories/{id}/move", coupon.getId()).with(user(me)).with(csrf())
                        .param("item", photo.getId().toString()).param("target", study.getId().toString())
                        .param("moveAck", "1"))
                .andExpect(flash().attribute("message", "1장을 옮겼어요."));
        assertThat(photo.getCategory()).isEqualTo(study);
        assertThat(photo.getExpiryStatus()).isEqualTo(ExpiryStatus.CONFIRMED);
    }

    @Test
    void 사진_정보에서_제목_메모_폴더를_바로_고친다() throws Exception {
        Screenshot photo = upload(me);
        String url = "/archive/screenshots/" + photo.getId();

        mockMvc.perform(post(url + "/title").param("title", " ").with(user(me)).with(csrf()))
                .andExpect(flash().attribute("error", "제목을 넣어 주세요."));
        mockMvc.perform(post(url + "/move").param("target", study.getId().toString()).with(user(me)).with(csrf()))
                .andExpect(flash().attribute("error", "제목을 넣어 주세요."));
        assertThat(photo.getCategory()).isNull();

        mockMvc.perform(post(url + "/move").param("target", study.getId().toString()).param("title", "강의 안내")
                .with(user(me)).with(csrf())).andExpect(redirectedUrl(url));
        mockMvc.perform(post(url + "/memo").param("memo", "3층").with(user(me)).with(csrf()))
                .andExpect(redirectedUrl(url));

        assertThat(photo.getCategory()).isEqualTo(study);
        assertThat(photo.getTitle()).isEqualTo("강의 안내");
        assertThat(photo.getMemo()).isEqualTo("3층");
    }

    @Test
    void 남의_사진은_사진_정보에서_고칠_수_없다() throws Exception {
        Screenshot theirs = upload(other);
        Screenshot mine = upload(me);
        mine.rename("내 사진");

        mockMvc.perform(post("/archive/screenshots/{id}/title", theirs.getId()).param("title", "바꿈")
                .with(user(me)).with(csrf())).andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/screenshots/{id}/memo", theirs.getId()).param("memo", "바꿈")
                .with(user(me)).with(csrf())).andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/screenshots/{id}/move", theirs.getId())
                .param("target", study.getId().toString()).with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());
        Category otherFolder = categoryRepository.findAllByUserIdOrderById(other.getId()).getFirst();
        mockMvc.perform(post("/archive/screenshots/{id}/move", mine.getId())
                .param("target", otherFolder.getId().toString()).with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(theirs.getTitle()).isNull();
        assertThat(mine.getCategory()).isNull();
    }

    @Test
    void 남의_사진이나_폴더로는_옮길_수_없다() throws Exception {
        Screenshot mine = upload(me);
        mine.organize(study);
        Screenshot notMine = upload(other);
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/categories/{id}/move", study.getId()).with(user(me)).with(csrf())
                        .param("item", mine.getId().toString()).param("target", theirs.getId().toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/categories/{id}/move", study.getId()).with(user(me)).with(csrf())
                        .param("item", mine.getId().toString(), notMine.getId().toString())
                        .param("target", coupon.getId().toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/archive/categories/{id}/move", theirs.getId()).with(user(me)).with(csrf())
                        .param("item", mine.getId().toString()).param("target", coupon.getId().toString()))
                .andExpect(status().isNotFound());

        assertThat(mine.getCategory()).isEqualTo(study);
    }

    @Test
    void 미정리에서_여러_장을_지운다_정리한_사진은_건너뛴다() throws Exception {
        Screenshot unsorted = upload(me);
        Screenshot later = upload(me);
        later.moveToLater();
        Screenshot organized = upload(me);
        organized.organize(study);
        screenshotRepository.flush();

        mockMvc.perform(post("/archive/unsorted/delete-selected").with(user(me)).with(csrf())
                        .param("item", unsorted.getId().toString(), later.getId().toString(),
                                organized.getId().toString()))
                .andExpect(redirectedUrl("/archive/unsorted"));

        assertThat(screenshotRepository.findById(unsorted.getId())).isEmpty();
        assertThat(screenshotRepository.findById(later.getId())).isEmpty();
        assertThat(screenshotRepository.findById(organized.getId())).isPresent();
    }

    @Test
    void 남의_사진이_섞이면_아무것도_지우지_않는다() throws Exception {
        Screenshot mine = upload(me);
        Screenshot notMine = upload(other);

        mockMvc.perform(post("/archive/unsorted/delete-selected").with(user(me)).with(csrf())
                        .param("item", mine.getId().toString(), notMine.getId().toString()))
                .andExpect(status().isNotFound());

        assertThat(screenshotRepository.findById(mine.getId())).isPresent();
    }

    @Test
    void 분석_계획은_본인의_사진만_20장까지_담는다() throws Exception {
        Screenshot mine = upload(me);
        Screenshot notMine = upload(other);

        mockMvc.perform(get("/ai/plan").with(user(me))
                        .param("pick", mine.getId().toString(), notMine.getId().toString()))
                .andExpect(jsonPath("$.requested").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0]").value(mine.getId()));
    }

    @Test
    void 스무_장이_넘으면_오래_올린_것부터_스무_장만_담는다() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 23; i++) {
            ids.add(upload(me).getId().toString());
        }

        mockMvc.perform(get("/ai/plan").with(user(me)).param("pick", ids.toArray(String[]::new)))
                .andExpect(jsonPath("$.requested").value(23))
                .andExpect(jsonPath("$.items.length()").value(20));
    }

    @Test
    void 하루_한도가_모자라면_남은_장수만_담고_없으면_비운다() throws Exception {
        for (long sent = 1; sent <= 18; sent++) {
            userAiQuota.recordSent(me.getId(), -sent);
        }
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.add(upload(me).getId().toString());
        }

        mockMvc.perform(get("/ai/plan").with(user(me)).param("pick", ids.toArray(String[]::new)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.remainingToday").value(2));

        userAiQuota.recordSent(me.getId(), -19L);
        userAiQuota.recordSent(me.getId(), -20L);
        mockMvc.perform(get("/ai/plan").with(user(me)).param("pick", ids.toArray(String[]::new)))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.remainingToday").value(0));
    }

    @Test
    void 폴더를_아이콘과_알림까지_만들고_고친다() throws Exception {
        mockMvc.perform(post("/categories").with(user(me)).with(csrf())
                        .param("name", "카페").param("icon", "cup").param("alert", "true").param("back", "archive"))
                .andExpect(redirectedUrl("/archive"));
        Category cafe = folder(me, "카페");
        assertThat(cafe.iconKey()).isEqualTo("cup");
        assertThat(cafe.isAlertEnabled()).isTrue();

        mockMvc.perform(post("/categories/{id}", cafe.getId()).with(user(me)).with(csrf())
                        .param("name", "커피").param("icon", "heart"))
                .andExpect(redirectedUrl("/categories"));
        assertThat(cafe.getName()).isEqualTo("커피");
        assertThat(cafe.iconKey()).isEqualTo("heart");
        assertThat(cafe.isAlertEnabled()).isFalse();
    }

    @Test
    void 아이콘을_고른_적_없는_기본_폴더는_이름에_맞는_아이콘을_쓴다() {
        assertThat(coupon.iconKey()).isEqualTo("coupon");
        assertThat(study.iconKey()).isEqualTo("study");
    }

    @Test
    void 새_이름은_10자까지이고_미정리는_쓸_수_없으며_남의_폴더는_고칠_수_없다() throws Exception {
        long before = categoryRepository.count();
        for (String name : new String[] {"열한글자가넘는폴더이름이야", "미정리"}) {
            mockMvc.perform(post("/categories").with(user(me)).with(csrf()).param("name", name));
        }
        assertThat(categoryRepository.count()).isEqualTo(before);

        mockMvc.perform(post("/categories/{id}", theirs.getId()).with(user(me)).with(csrf())
                        .param("name", "뺏기").param("icon", "cup"))
                .andExpect(status().isNotFound());
        assertThat(theirs.getName()).isEqualTo("쿠폰");
    }

    @Test
    void 고르기_화면은_본인의_미정리_사진만_보여준다() throws Exception {
        Screenshot mine = upload(me);
        Screenshot organized = upload(me);
        organized.organize(study);
        Screenshot notMine = upload(other);
        screenshotRepository.flush();

        mockMvc.perform(get("/pick").with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + mine.getId() + "\"")))
                .andExpect(content().string(not(containsString("/screenshots/" + organized.getId() + "/"))))
                .andExpect(content().string(not(containsString("/screenshots/" + notMine.getId() + "/"))));
    }

    @Test
    void 정리_화면은_남의_사진을_골라도_담지_않는다() throws Exception {
        Screenshot mine = upload(me);
        Screenshot notMine = upload(other);

        mockMvc.perform(get("/organize").with(user(me))
                        .param("pick", mine.getId().toString(), notMine.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-id=\"" + mine.getId() + "\"")))
                .andExpect(content().string(not(containsString("data-id=\"" + notMine.getId() + "\""))));
    }

    @Test
    void 결과_화면은_정리한_것만_보여주고_상세의_뒤로_가기가_돌아온다() throws Exception {
        Screenshot done = upload(me);
        done.organize(study);
        done.rename("스택 정리");
        Screenshot left = upload(me);
        Screenshot notMine = upload(other);
        notMine.organize(theirs);
        notMine.rename("남의 제목");
        screenshotRepository.flush();
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(get("/organize/done").with(user(me)).session(session).param("item",
                        done.getId().toString(), left.getId().toString(), notMine.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("스택 정리")))
                .andExpect(content().string(containsString("1장 정리했어요")))
                .andExpect(content().string(containsString("<b>1장</b>은 미정리에 남아 있어요.")))
                .andExpect(content().string(not(containsString("남의 제목"))));
        mockMvc.perform(get("/archive/screenshots/{id}", done.getId()).param("from", "done")
                        .with(user(me)).session(session))
                .andExpect(content().string(containsString("href=\"/organize/done?item=" + done.getId())));
    }

    @Test
    void 정리한_것이_없으면_결과_대신_홈으로_간다() throws Exception {
        Screenshot left = upload(me);

        mockMvc.perform(get("/organize/done").with(user(me)).param("item", left.getId().toString()))
                .andExpect(redirectedUrl("/"));
    }

    private Category folder(LoginUser owner, String name) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).stream()
                .filter(category -> category.getName().equals(name)).findFirst().orElseThrow();
    }

    private Screenshot upload(LoginUser owner) {
        User saved = userRepository.findById(owner.getId()).orElseThrow();
        String name = UUID.randomUUID().toString();
        return screenshotRepository.saveAndFlush(
                Screenshot.upload(saved, name + ".png", "image/png", name, null, Instant.now()));
    }
}
