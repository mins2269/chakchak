package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.dto.ExpiryField;
import com.chakchak.dto.ReviewDecision;
import com.chakchak.dto.ReviewItem;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiReviewService;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.ExpiryNotAvailableException;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.ScreenshotNotFoundException;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** 만료일 지정: 사용자 모드, AI 최종 확인, 상세. 기본 폴더 중 '쿠폰'만 알림이 켜져 있다. */
class ExpiryTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final LocalDate AI_DATE = LocalDate.of(2099, 12, 31);
    private static final LocalDate MY_DATE = LocalDate.of(2099, 1, 15);

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired AiReviewService reviewService;
    @Autowired ArchiveService archiveService;
    @Autowired ExpiryService expiryService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;

    LoginUser me;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
    }

    @Test
    void 등록에는_날짜가_필요하고_저장할_수_없는_연도는_거절한다() {
        assertThatThrownBy(() -> new ExpirySelection(ExpiryChoice.REGISTER, null))
                .isInstanceOf(InvalidDraftException.class);
        assertThatThrownBy(() -> new ExpirySelection(ExpiryChoice.REGISTER, LocalDate.of(10000, 1, 1)))
                .isInstanceOf(InvalidDraftException.class);
    }

    @Test
    void AI_확인은_누르지_않으면_확인_필요에_두고_누른_선택만_반영한다() throws Exception {
        Screenshot untouched = reviewable();
        Screenshot registered = reviewable();
        List<ReviewItem> items = reviewService.open(me.getId()).items();
        assertThat(items.getFirst().expiry().label()).isEqualTo("2099-12-31");
        mockMvc.perform(get("/ai/review").with(user(me)))
                .andExpect(content().string(containsString("name=\"expiry-choice-" + untouched.getId() + "\"")))
                .andExpect(content().string(containsString("value=\"2099-12-31\"")));

        mockMvc.perform(post("/ai/review/apply").with(user(me)).with(csrf())
                        .param("item", items.get(0).id() + "_" + items.get(0).version(),
                                items.get(1).id() + "_" + items.get(1).version())
                        .param("action-" + untouched.getId(), "ORGANIZE")
                        .param("title-" + untouched.getId(), "교환권")
                        .param("title-" + registered.getId(), "교환권")
                        .param("category-" + untouched.getId(), category(me, "쿠폰").getId().toString())
                        .param("expiry-choice-" + untouched.getId(), "")
                        .param("expiry-date-" + untouched.getId(), "")
                        .param("action-" + registered.getId(), "ORGANIZE")
                        .param("category-" + registered.getId(), category(me, "쿠폰").getId().toString())
                        .param("expiry-choice-" + registered.getId(), "REGISTER")
                        .param("expiry-date-" + registered.getId(), MY_DATE.toString()))
                .andExpect(status().is3xxRedirection());

        assertExpiry(untouched, ExpiryStatus.UNCONFIRMED, null);
        assertExpiry(registered, ExpiryStatus.CONFIRMED, MY_DATE);
    }

    @Test
    void AI_확인은_고친_날짜를_이어서_보여준다() {
        Screenshot screenshot = reviewable();
        reviewService.edit(me.getId(), screenshot.getId(), category(me, "쿠폰").getId(), "교환권", null, MY_DATE);

        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        assertThat(item.expiry().label()).isEqualTo("2099-01-15 등록");
    }

    @Test
    void AI_확인에서_삭제하지_않는_나중에는_알림_폴더의_등록한_날짜를_보관한다() {
        Screenshot screenshot = reviewable();
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(), DraftAction.LATER,
                category(me, "쿠폰").getId(), "", "", ExpiryChoice.REGISTER, MY_DATE)));

        assertExpiry(screenshot, ExpiryStatus.CONFIRMED, MY_DATE);
    }

    @Test
    void 상세에서_바로_저장하고_결과를_알린다() throws Exception {
        Screenshot screenshot = organized("쿠폰");
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("만료일 지정")))
                .andExpect(content().string(containsString("/archive/screenshots/" + screenshot.getId() + "/expiry")));

        detail(screenshot, "CHECK_LATER", "").andExpect(flash().attribute("message", "확인 필요에 두었어요."));
        detail(screenshot, "REGISTER", "2000-01-01").andExpect(flash().attribute("message", "지난 날짜예요."));
        detail(screenshot, "REGISTER", MY_DATE.toString())
                .andExpect(flash().attribute("message", "알림에 등록했어요."));
        detail(screenshot, "CHECK_LATER", "")
                .andExpect(flash().attribute("message", "등록한 날짜를 그대로 두었어요."));
        assertExpiry(screenshot, ExpiryStatus.CONFIRMED, MY_DATE);
        detail(screenshot, "NONE", "").andExpect(flash().attribute("message", "만료일 없음으로 저장했어요."));
        assertExpiry(screenshot, ExpiryStatus.NONE, null);
        detail(screenshot, "REGISTER", "").andExpect(flash().attribute("error", "등록할 만료일을 골라 주세요."));
        assertExpiry(screenshot, ExpiryStatus.NONE, null);
    }

    @Test
    void 알림이_꺼진_폴더와_남의_스크린샷은_상세에서_지정할_수_없다() throws Exception {
        Screenshot quiet = organized("공부");
        Screenshot mine = organized("쿠폰");
        LoginUser stranger = signUp("other@example.com");

        mockMvc.perform(get("/archive/screenshots/{id}", quiet.getId()).with(user(me)))
                .andExpect(content().string(not(containsString("만료일 지정"))));
        assertThat(archiveService.detail(me.getId(), quiet.getId()).expiry()).isNull();
        ExpirySelection selection = new ExpirySelection(ExpiryChoice.REGISTER, MY_DATE);
        assertThatThrownBy(() -> expiryService.choose(me.getId(), quiet.getId(), selection))
                .isInstanceOf(ExpiryNotAvailableException.class);
        assertThatThrownBy(() -> expiryService.choose(stranger.getId(), mine.getId(), selection))
                .isInstanceOf(ScreenshotNotFoundException.class);
        assertExpiry(mine, ExpiryStatus.UNCONFIRMED, null);
    }

    private org.springframework.test.web.servlet.ResultActions detail(Screenshot screenshot, String choice,
                                                                      String date) throws Exception {
        return mockMvc.perform(post("/archive/screenshots/{id}/expiry", screenshot.getId())
                .with(user(me)).with(csrf()).param("choice", choice).param("date", date));
    }

    private void assertExpiry(Screenshot screenshot, ExpiryStatus status, LocalDate date) {
        assertThat(screenshot.getExpiryStatus()).isEqualTo(status);
        assertThat(screenshot.getExpiryDate()).isEqualTo(date);
    }

    private Screenshot organized(String folder) {
        Screenshot screenshot = screenshot();
        screenshot.organize(category(me, folder));
        return screenshot;
    }

    private void suggest(Screenshot screenshot) {
        User owner = screenshot.getUser();
        Category coupon = categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(screenshot, coupon, "교환권", null, AI_DATE,
                "유효기간 2099.12.31", BASE.plusSeconds(sequence)));
    }

    private Screenshot reviewable() {
        agree();
        Screenshot screenshot = screenshot();
        suggest(screenshot);
        screenshot.reviewExisting(analysisResultRepository.findById(screenshot.getId()).orElseThrow());
        return screenshot;
    }

    private void agree() {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);
    }

    private Screenshot screenshot() {
        return screenshot(me);
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "expiry-" + number + ".png", "image/png",
                "expiry-" + number, null, BASE.plusSeconds(number)));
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
