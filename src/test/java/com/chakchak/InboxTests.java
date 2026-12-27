package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.AlertItem;
import com.chakchak.dto.ConfirmItem;
import com.chakchak.dto.Inbox;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.InboxService;
import com.chakchak.service.NotUsableException;
import com.chakchak.service.ScreenshotNotFoundException;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** 알림 탭. 기본 폴더 중 '쿠폰'만 알림이 켜져 있다. */
class InboxTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired InboxService inboxService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;

    final LocalDate today = LocalDate.now(Screenshot.ZONE);
    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 확인_필요_다가오는_알림_만료된_항목을_나눠_보여준다() {
        Screenshot unconfirmed = organized(me, "쿠폰");
        Screenshot later = confirmed(today.plusDays(10));
        Screenshot onDay = confirmed(today);
        Screenshot expired = confirmed(today.minusDays(2));
        Screenshot longExpired = confirmed(today.minusDays(20));
        organized(me, "쿠폰").markNoExpiry();
        confirmed(today.plusDays(1)).markUsed(today, BASE);
        organized(me, "공부"); // 알림이 꺼진 폴더
        confirmed(today.plusDays(1)).moveToLater();
        organized(other, "쿠폰");

        Inbox inbox = inboxService.open(me.getId(), Set.of(), today);

        assertThat(inbox.toConfirm().items()).extracting(ConfirmItem::id).containsExactly(unconfirmed.getId());
        assertThat(inbox.upcoming().items()).extracting(AlertItem::id).containsExactly(onDay.getId(), later.getId());
        assertThat(inbox.upcoming().items()).extracting(AlertItem::dday).containsExactly("D-day", "D-10");
        assertThat(inbox.expired().items()).extracting(AlertItem::id).containsExactly(expired.getId(), longExpired.getId());
    }

    @Test
    void 세_구역은_3개까지_보여주고_전체_수를_제목에_쓴다() throws Exception {
        for (int days = 5; days >= 1; days--) {
            confirmed(today.plusDays(days));
            confirmed(today.minusDays(days));
            organized(me, "쿠폰");
        }

        Inbox folded = inboxService.open(me.getId(), Set.of(), today);
        assertThat(folded.upcoming().items()).extracting(AlertItem::dday).containsExactly("D-1", "D-2", "D-3");
        assertThat(List.of(folded.toConfirm(), folded.upcoming(), folded.expired())).allSatisfy(section -> {
            assertThat(section.items()).hasSize(3);
            assertThat(section.total()).isEqualTo(5);
        });
        Inbox opened = inboxService.open(me.getId(), Set.of("expired"), today);
        assertThat(opened.expired().items()).hasSize(5);
        assertThat(opened.upcoming().items()).hasSize(3);
        assertThat(opened.expired().toggled()).isEmpty();
        assertThat(opened.upcoming().toggled()).containsExactly("expired", "upcoming");

        mockMvc.perform(get("/notifications").with(user(me)))
                .andExpect(content().string(containsString("확인 필요 5")))
                .andExpect(content().string(containsString("다가오는 알림 5")))
                .andExpect(content().string(containsString("만료된 항목 5")))
                .andExpect(content().string(containsString("href=\"/notifications?all=confirm#confirm\"")))
                .andExpect(content().string(containsString("전체 보기 (5)")))
                .andExpect(content().string(not(containsString("3개만 보기"))));
        mockMvc.perform(get("/notifications").param("all", "expired").with(user(me)))
                .andExpect(content().string(containsString("최근 3개만 보기")))
                .andExpect(content().string(containsString("href=\"/notifications?all=expired&amp;all=upcoming#upcoming\"")));
    }

    @Test
    void 제목_대신_폴더_이름과_작은_사진을_보여준다() throws Exception {
        Screenshot unconfirmed = organized(me, "쿠폰");
        unconfirmed.rename("숨은 제목 하나");
        Screenshot upcoming = confirmed(today.plusDays(3));
        upcoming.rename("숨은 제목 둘");
        Screenshot expired = confirmed(today.minusDays(3));

        Inbox inbox = inboxService.open(me.getId(), Set.of(), today);

        assertThat(inbox.toConfirm().items()).extracting(ConfirmItem::folder, ConfirmItem::takenOn)
                .containsExactly(tuple("쿠폰", unconfirmed.getTakenOn()));
        assertThat(inbox.upcoming().items()).extracting(AlertItem::name).containsExactly("쿠폰");
        assertThat(inbox.expired().items()).extracting(AlertItem::name).containsExactly("쿠폰");
        String full = today.plusDays(3).format(java.time.format.DateTimeFormatter.ofPattern("yyyy.MM.dd"));
        assertThat(inboxService.usableName(me.getId(), upcoming.getId(), today)).isEqualTo("쿠폰 · " + full + " 만료");
        String html = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/notifications").with(org.springframework.security.test.web.servlet.request
                                .SecurityMockMvcRequestPostProcessors.user(me)))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).doesNotContain("숨은 제목");
        for (Screenshot screenshot : List.of(unconfirmed, upcoming, expired)) {
            assertThat(html).contains("class=\"thumb\" src=\"/screenshots/" + screenshot.getId() + "/image\"");
        }
    }

    @Test
    void 구역에_3개_이하면_전체_보기가_없다() throws Exception {
        for (int days = 1; days <= 3; days++) {
            confirmed(today.plusDays(days));
        }

        mockMvc.perform(get("/notifications").with(user(me)))
                .andExpect(content().string(containsString("다가오는 알림 3")))
                .andExpect(content().string(not(containsString("전체 보기"))));
    }

    @Test
    void 확인_필요는_AI가_읽은_만료일이_가까운_순이고_날짜가_없으면_뒤다() {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);
        Screenshot far = suggested(LocalDate.of(2099, 12, 20));
        Screenshot none = organized(me, "쿠폰");
        Screenshot near = suggested(LocalDate.of(2099, 1, 5));
        Screenshot newestNone = organized(me, "쿠폰");

        assertThat(inboxService.open(me.getId(), Set.of("confirm"), today).toConfirm().items())
                .extracting(ConfirmItem::id)
                .containsExactly(near.getId(), far.getId(), newestNone.getId(), none.getId());
    }

    @Test
    void 확인_필요는_동의한_경우에만_AI_제안을_먼저_보여준다() throws Exception {
        Screenshot screenshot = suggested(LocalDate.of(2099, 12, 20));
        assertThat(inboxService.open(me.getId(), Set.of(), today).toConfirm().items().getFirst().aiDate()).isNull();
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);

        assertThat(inboxService.open(me.getId(), Set.of(), today).toConfirm().items().getFirst().aiDate())
                .isEqualTo("2099.12.20");
        mockMvc.perform(get("/notifications/{id}/expiry", screenshot.getId()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"2099-12-20\"")))
                .andExpect(content().string(containsString("유효기간 2099.12.20")))
                .andExpect(content().string(containsString("class=\"btn btn-danger btn-mid\"")));
    }

    @Test
    void 확인_필요에서_등록하면_알림_탭으로_돌아간다() throws Exception {
        Screenshot screenshot = organized(me, "쿠폰");

        mockMvc.perform(post("/notifications/{id}/expiry", screenshot.getId()).with(user(me)).with(csrf())
                        .param("choice", "REGISTER").param("date", today.plusDays(3).toString()))
                .andExpect(redirectedUrl("/notifications#return"))
                .andExpect(flash().attribute("message", "알림에 등록했어요."));

        assertThat(screenshot.getExpiryStatus()).isEqualTo(ExpiryStatus.CONFIRMED);
        mockMvc.perform(post("/notifications/{id}/expiry", screenshot.getId()).with(user(me)).with(csrf())
                        .param("choice", "REGISTER").param("date", ""))
                .andExpect(redirectedUrl("/notifications/" + screenshot.getId() + "/expiry"));
    }

    @Test
    void 사용_완료는_확인창을_거치고_다가오는_알림만_할_수_있다() throws Exception {
        Screenshot screenshot = confirmed(today.plusDays(1));
        Screenshot expired = confirmed(today.minusDays(1));

        mockMvc.perform(get("/notifications/{id}/used", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("되돌릴 수 없어요")));
        assertThat(screenshot.getUsedAt()).isNull();
        assertThatThrownBy(() -> inboxService.markUsed(other.getId(), screenshot.getId(), today))
                .isInstanceOf(ScreenshotNotFoundException.class);
        assertThatThrownBy(() -> inboxService.markUsed(me.getId(), expired.getId(), today))
                .isInstanceOf(NotUsableException.class);

        mockMvc.perform(post("/notifications/{id}/used", screenshot.getId()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/notifications#return"));

        assertThat(screenshot.getUsedAt()).isNotNull();
        assertThat(inboxService.open(me.getId(), Set.of(), today).upcoming().items()).isEmpty();
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("<span>사용 완료</span>")))
                .andExpect(content().string(not(containsString("만료일 지정"))));
    }

    @Test
    void 알림에서_삭제하면_알림_탭으로_돌아간다() throws Exception {
        Screenshot expired = confirmed(today.minusDays(1));
        mockMvc.perform(get("/archive/screenshots/{id}/delete", expired.getId()).param("from", "notifications")
                        .with(user(me)))
                .andExpect(content().string(containsString("name=\"from\" value=\"notifications\"")));

        mockMvc.perform(post("/archive/screenshots/{id}/delete", expired.getId()).param("from", "notifications")
                        .with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/notifications#return"))
                .andExpect(flash().attribute("message", "삭제했습니다. 사진의 원본은 남아 있어요."));
    }

    @Test
    void 알림_탭에서_연_상세는_알림_탭을_고른_채_알림으로_돌아간다() throws Exception {
        Screenshot screenshot = confirmed(today.plusDays(1));
        String detail = "/archive/screenshots/" + screenshot.getId();

        mockMvc.perform(get("/notifications").with(user(me)))
                .andExpect(content().string(containsString("href=\"" + detail + "?from=notifications\"")));
        mockMvc.perform(get(detail).param("from", "notifications").with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"알림으로\"")))
                .andExpect(content().string(containsString("href=\"/notifications#return\"")))
                .andExpect(content().string(containsString("<a href=\"/notifications\" aria-current=\"page\">")))
                .andExpect(content().string(containsString(detail + "/expiry?from=notifications")))
                .andExpect(content().string(containsString("action=\"" + detail + "/delete\"")));
        mockMvc.perform(get(detail).with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"폴더로\"")))
                .andExpect(content().string(containsString("<a href=\"/archive\" aria-current=\"page\">")));
        mockMvc.perform(get(detail).param("from", "elsewhere").with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"폴더로\"")))
                .andExpect(content().string(not(containsString("elsewhere"))));
        mockMvc.perform(post(detail + "/expiry").param("from", "notifications").param("choice", "REGISTER")
                        .param("date", today.plusDays(5).toString()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl(detail + "?from=notifications"));
        // 상세에서 연 삭제 확인은 상세로, 알림 탭의 줄에서 연 것은 알림 탭으로 취소한다.
        mockMvc.perform(get(detail + "/delete").param("from", "notifications").param("back", "detail").with(user(me)))
                .andExpect(content().string(containsString("href=\"" + detail + "?from=notifications\"")));
        mockMvc.perform(get(detail + "/delete").param("from", "notifications").with(user(me)))
                .andExpect(content().string(containsString("href=\"/notifications#return\"")));
    }

    @Test
    void 알림_탭에서_펼친_구역은_다녀온_뒤에도_펼쳐_둔다() throws Exception {
        Screenshot screenshot = confirmed(today.plusDays(1));
        var session = new MockHttpSession();
        mockMvc.perform(get("/notifications").param("all", "upcoming", "expired", "bad&x=1").session(session)
                .with(user(me)));
        String back = "/notifications?all=upcoming&all=expired#return";

        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).param("from", "notifications")
                        .session(session).with(user(me)))
                .andExpect(content().string(containsString("href=\"/notifications?all=upcoming&amp;all=expired#return\"")));
        mockMvc.perform(post("/notifications/{id}/used", screenshot.getId()).session(session).with(user(me))
                        .with(csrf()))
                .andExpect(redirectedUrl(back));
        mockMvc.perform(post("/archive/screenshots/{id}/delete", screenshot.getId()).param("from", "notifications")
                        .param("back", "detail").session(session).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl(back));
    }

    /** AI가 만료일을 읽었지만 확인하지 않은 알림 폴더의 항목 */
    private Screenshot suggested(LocalDate aiDate) {
        Screenshot screenshot = uploaded(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(screenshot, null, "교환권", null,
                aiDate, "유효기간 " + aiDate.toString().replace('-', '.'), BASE));
        screenshot.organize(category(me, "쿠폰"));
        return screenshot;
    }

    private Screenshot confirmed(LocalDate expiry) {
        Screenshot screenshot = organized(me, "쿠폰");
        screenshot.confirmExpiry(expiry);
        return screenshot;
    }

    private Screenshot organized(LoginUser owner, String folder) {
        Screenshot screenshot = uploaded(owner);
        screenshot.organize(category(owner, folder));
        return screenshot;
    }

    private Screenshot uploaded(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "inbox-" + number + ".png",
                "image/png", "inbox-" + number, null, BASE.plusSeconds(number)));
    }

    private Category category(LoginUser owner, String name) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).stream()
                .filter(category -> category.getName().equals(name)).findFirst().orElseThrow();
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
