package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisTask;
import com.chakchak.dto.ApplySummary;
import com.chakchak.dto.ReviewDecision;
import com.chakchak.dto.ReviewItem;
import com.chakchak.dto.ReviewSession;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiReviewService;
import com.chakchak.service.AnalysisProcessService;
import com.chakchak.service.AnalysisRequestService;
import com.chakchak.service.CategoryRequiredException;
import com.chakchak.service.CategoryService;
import com.chakchak.service.ResultChangedException;
import com.chakchak.service.UserService;
import com.chakchak.domain.InvalidDraftException;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AI 모드의 최종 확인과 '정리 적용'. OCR과 AI는 가짜다. */
class AiReviewTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired AiReviewService reviewService;
    @Autowired AnalysisRequestService analysisRequestService;
    @Autowired AnalysisProcessService processService;
    @Autowired CategoryService categoryService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired DraftRepository draftRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EntityManager entityManager;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @Test
    void 확인_화면은_원본과_제안과_근거를_보여주고_다른_항목은_뺀다() throws Exception {
        Screenshot reviewing = reviewable(me, "쿠폰", "카페 쿠폰", "카페,할인", LocalDate.of(2026, 12, 31),
                "유효기간 2026-12-31 까지");
        screenshot(me); // 미정리
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req", BASE);
        reviewable(other, "쿠폰", "남의 제목", null, null, null);

        ReviewSession session = reviewService.open(me.getId());

        assertThat(session.items()).extracting(ReviewItem::id).containsExactly(reviewing.getId());
        assertThat(session.pendingCount()).isEqualTo(1);
        ReviewItem item = session.items().getFirst();
        assertThat(item.categoryId()).isEqualTo(category(me, "쿠폰").getId());
        assertThat(item.title()).isEqualTo("카페 쿠폰");
        assertThat(item.memo()).isEmpty();
        assertThat(item.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(item.evidence()).isEqualTo("유효기간 2026-12-31 까지");
        assertThat(item.action()).isEqualTo(DraftAction.ORGANIZE);

        mockMvc.perform(get("/ai/review").with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("카페 쿠폰")))
                .andExpect(content().string(containsString("쿠폰 · 2026-12-31 만료")))
                .andExpect(content().string(containsString("/screenshots/" + reviewing.getId() + "/thumbnail")))
                .andExpect(content().string(containsString("href=\"/ai/review/" + reviewing.getId() + "\"")))
                .andExpect(content().string(containsString("이대로 정리하기")))
                // 태그는 화면에 없다.
                .andExpect(content().string(not(containsString("#카페"))))
                .andExpect(content().string(not(containsString("남의 제목"))));
        mockMvc.perform(get("/ai/review/" + reviewing.getId()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h1>고치기</h1>")))
                .andExpect(content().string(containsString("value=\"카페 쿠폰\"")))
                .andExpect(content().string(containsString("value=\"2026-12-31\"")))
                .andExpect(content().string(containsString("유효기간 2026-12-31 까지")));
        mockMvc.perform(get("/ai/review")).andExpect(status().is3xxRedirection());
    }

    @Test
    void 제안한_카테고리가_없으면_해당_없음으로_보여주고_고르게_한다() throws Exception {
        reviewable(me, null, "분류 모를 사진", null, null, null);

        assertThat(reviewService.open(me.getId()).items().getFirst().categoryId()).isNull();
        mockMvc.perform(get("/ai/review").with(user(me)))
                .andExpect(content().string(containsString("폴더를 골라 주세요")));
    }

    @Test
    void 제안한_카테고리를_지우면_해당_없음이_된다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);

        categoryService.delete(me.getId(), category(me, "쿠폰").getId());

        assertThat(reviewService.open(me.getId()).items().getFirst().categoryId()).isNull();
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 정리_적용하면_제안을_반영하고_보여준_만료일을_등록하며_태그는_저장하지_않는다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "카페 쿠폰", "카페,할인", LocalDate.of(2026, 12, 31),
                "유효기간 2026-12-31 까지");
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        ApplySummary summary = reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(),
                item.action(), item.categoryId(), item.title(), "내가 쓴 메모", item.expiryChoice(), item.expiryDate())));

        assertThat(summary).isEqualTo(new ApplySummary(1, 0, 0));
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(screenshot.getCategory().getName()).isEqualTo("쿠폰");
        assertThat(screenshot.getTitle()).isEqualTo("카페 쿠폰");
        assertThat(screenshot.getTags()).isEmpty();
        assertThat(screenshot.getMemo()).isEqualTo("내가 쓴 메모");
        assertThat(screenshot.getExpiryStatus()).isEqualTo(ExpiryStatus.CONFIRMED);
        assertThat(screenshot.getExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        AnalysisResult result = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(result.isApplied()).isTrue();
        assertThat(result.isReusable()).isFalse();
    }

    @Test
    void 알림이_꺼진_폴더의_만료일은_보여주지도_등록하지도_않는다() {
        reviewable(me, "공부", "시험 안내", null, LocalDate.of(2026, 12, 31), "시험 2026-12-31");

        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        assertThat(item.expiryLabel()).isEmpty();
        assertThat(item.expiryChoice()).isNull();
        assertThat(item.expiryDate()).isNull();
    }

    @Test
    void 고치기의_완료는_초안만_바꾸고_날짜를_비우면_확인_필요에_둔다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "AI 제목", null, LocalDate.of(2026, 12, 31), "2026-12-31");

        reviewService.edit(me.getId(), screenshot.getId(), category(me, "쿠폰").getId(), " 내 제목 ", "메모", null);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.getTitle()).isNull();
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        assertThat(item.title()).isEqualTo("내 제목");
        assertThat(item.memo()).isEqualTo("메모");
        assertThat(item.expiryLabel()).isEqualTo("만료일 확인 필요");
        assertThat(item.dateInput()).isNull();

        reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(), item.action(),
                item.categoryId(), item.title(), item.memo(), item.expiryChoice(), item.expiryDate())));

        assertThat(screenshot.getTitle()).isEqualTo("내 제목");
        assertThat(screenshot.getExpiryStatus()).isEqualTo(ExpiryStatus.UNCONFIRMED);
    }

    @Test
    void 고치기에서_폴더와_제목이_없으면_이유를_알린다() throws Exception {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        Long id = screenshot.getId();

        mockMvc.perform(post("/ai/review/" + id).param("title", "제목").with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai/review/" + id))
                .andExpect(flash().attribute("error", "폴더를 골라 주세요."));
        mockMvc.perform(post("/ai/review/" + id).param("categoryId", category(me, "쿠폰").getId().toString())
                        .param("title", "  ").with(user(me)).with(csrf()))
                .andExpect(flash().attribute("error", "제목을 넣어 주세요."));
        assertThat(draftRepository.findById(id)).isEmpty();
    }

    @Test
    void 남의_사진과_폴더는_고치거나_미루거나_지울_수_없다() throws Exception {
        Screenshot mine = reviewable(me, "쿠폰", "제목", null, null, null);
        Screenshot theirs = reviewable(other, "쿠폰", "남의 것", null, null, null);
        String coupon = category(me, "쿠폰").getId().toString();

        mockMvc.perform(get("/ai/review/" + theirs.getId()).with(user(me)))
                .andExpect(redirectedUrl("/ai/review"));
        mockMvc.perform(post("/ai/review/" + theirs.getId()).param("categoryId", coupon).param("title", "가로채기")
                .with(user(me)).with(csrf())).andExpect(redirectedUrl("/ai/review"));
        mockMvc.perform(post("/ai/review/" + theirs.getId() + "/later").with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai/review"));
        mockMvc.perform(post("/ai/review/" + theirs.getId() + "/delete").with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/ai/review/" + mine.getId())
                        .param("categoryId", category(other, "쿠폰").getId().toString()).param("title", "제목")
                        .with(user(me)).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(draftRepository.findById(theirs.getId())).isEmpty();
        assertThat(screenshotRepository.findById(theirs.getId())).isPresent();
    }

    @Test
    void 고치기의_나중에와_삭제() throws Exception {
        Screenshot later = reviewable(me, "쿠폰", "AI 제목", null, LocalDate.of(2026, 12, 31), "2026-12-31");
        Screenshot gone = reviewable(me, "쿠폰", "지울 것", null, null, null);

        mockMvc.perform(post("/ai/review/" + later.getId() + "/later")
                        .param("categoryId", category(me, "쿠폰").getId().toString()).param("title", "AI 제목")
                        .with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai/review"));
        mockMvc.perform(get("/ai/review").with(user(me)))
                .andExpect(content().string(containsString("나중에 · 미정리에 남아요")));
        mockMvc.perform(post("/ai/review/" + gone.getId() + "/delete").with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai/review"));
        assertThat(screenshotRepository.findById(gone.getId())).isEmpty();

        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        assertThat(item.later()).isTrue();
        reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(), item.action(),
                item.categoryId(), item.title(), item.memo(), item.expiryChoice(), item.expiryDate())));

        assertThat(later.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(later.getExpiryStatus()).isEqualTo(ExpiryStatus.UNCONFIRMED);
    }

    @Test
    void 사용자가_고친_값이_제안보다_우선한다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "AI 제목", "카페", null, null);
        screenshot.rename("내 제목");
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        assertThat(item.title()).isEqualTo("내 제목");

        reviewService.apply(me.getId(), List.of(decision(item, DraftAction.ORGANIZE, category(me, "공부").getId(), " 메모 ")));

        assertThat(screenshot.getCategory().getName()).isEqualTo("공부");
        assertThat(screenshot.getTitle()).isEqualTo("내 제목");
        assertThat(screenshot.getMemo()).isEqualTo("메모");
    }

    @Test
    void 카테고리가_없으면_정리를_막고_아무것도_바꾸지_않는다() {
        Screenshot unknown = reviewable(me, null, "제목", null, null, null);
        Screenshot fine = reviewable(me, "쿠폰", "제목", null, null, null);
        List<ReviewItem> items = reviewService.open(me.getId()).items();

        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(
                decision(items.get(0), DraftAction.ORGANIZE, null, ""),
                decision(items.get(1), DraftAction.ORGANIZE, items.get(1).categoryId(), ""))))
                .isInstanceOf(CategoryRequiredException.class);

        assertThat(unknown.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(fine.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(analysisResultRepository.findById(fine.getId()).orElseThrow().isApplied()).isFalse();
    }

    @Test
    void 나중에는_카테고리가_필요_없고_제안을_적용하지_않고_남겨_다시_쓴다() {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);
        Screenshot screenshot = reviewable(me, null, "AI 제목", "카페,할인", LocalDate.of(2026, 12, 31),
                "유효기간 2026-12-31 까지");
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        // AI 태그는 고치지 않았고, 메모만 적었다.
        ApplySummary summary = reviewService.apply(me.getId(), List.of(
                decision(item, DraftAction.LATER, null, "나중에 볼 메모")));

        assertThat(summary).isEqualTo(new ApplySummary(0, 1, 0));
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.isLater()).isTrue();
        assertThat(screenshot.getCategory()).isNull();
        assertThat(screenshot.getMemo()).isEqualTo("나중에 볼 메모");
        // 고치지 않은 AI 태그와 제목은 스크린샷에 남기지 않는다.
        assertThat(screenshot.getTags()).isEmpty();
        assertThat(screenshot.getTitle()).isNull();
        AnalysisResult result = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(result.isReusable()).isTrue();
        assertThat(result.getExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));

        // 다시 AI 모드로 보내면 AI를 부르지 않고 바로 확인 화면에 올린다.
        analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.isLater()).isFalse();
        ReviewItem again = reviewService.open(me.getId()).items().getFirst();
        assertThat(again.memo()).isEqualTo("나중에 볼 메모");
    }

    @Test
    void 나중에를_고르며_직접_고친_제목은_남긴다() {
        Screenshot screenshot = reviewable(me, null, "AI 제목", "카페", null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(), DraftAction.LATER, null,
                "내가 고친 제목", "", null, null)));

        assertThat(screenshot.getTitle()).isEqualTo("내가 고친 제목");
        assertThat(screenshot.getTags()).isEmpty();
    }

    @Test
    void 삭제하면_스크린샷과_제안을_지우고_파일은_커밋_뒤에_지운다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        Long id = screenshot.getId();
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        ApplySummary summary = reviewService.apply(me.getId(),
                List.of(decision(item, DraftAction.DELETE, null, "")));
        entityManager.flush();
        entityManager.clear();

        assertThat(summary).isEqualTo(new ApplySummary(0, 0, 1));
        assertThat(screenshotRepository.findById(id)).isEmpty();
        assertThat(analysisResultRepository.findById(id)).isEmpty();
    }

    @Test
    void 삭제가_실패해_롤백하면_파일을_지우지_않는다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        doThrow(new DataAccessResourceFailureException("삭제 실패"))
                .when(screenshotRepository).delete(any(Screenshot.class));

        assertThatThrownBy(() -> reviewService.apply(me.getId(),
                List.of(decision(item, DraftAction.DELETE, null, ""))))
                .isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 정리와_나중에와_삭제를_한_번에_적용한다() {
        reviewable(me, "쿠폰", "정리할 것", null, null, null);
        reviewable(me, null, "나중에 할 것", null, null, null);
        reviewable(me, "공부", "지울 것", null, null, null);
        List<ReviewItem> items = reviewService.open(me.getId()).items();

        ApplySummary summary = reviewService.apply(me.getId(), List.of(
                decision(items.get(0), DraftAction.ORGANIZE, items.get(0).categoryId(), ""),
                decision(items.get(1), DraftAction.LATER, null, ""),
                decision(items.get(2), DraftAction.DELETE, null, "")));

        assertThat(summary).isEqualTo(new ApplySummary(1, 1, 1));
        assertThat(reviewService.open(me.getId()).items()).isEmpty();
    }

    @Test
    void 같은_요청을_다시_보내면_이미_처리했으므로_거절한다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        List<ReviewDecision> decisions = List.of(
                decision(item, DraftAction.ORGANIZE, item.categoryId(), ""));
        reviewService.apply(me.getId(), decisions);

        assertThatThrownBy(() -> reviewService.apply(me.getId(), decisions)).isInstanceOf(ResultChangedException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
    }

    @Test
    void 화면을_본_뒤_다시_분석했으면_적용하지_않는다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        // 다른 탭에서 제안이 바뀌었다.
        analysisResultRepository.findById(screenshot.getId()).orElseThrow()
                .suggest(null, "새 제목", null, null, BASE.plusSeconds(60));

        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(
                decision(item, DraftAction.ORGANIZE, item.categoryId(), ""))))
                .isInstanceOf(ResultChangedException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 다른_사용자의_항목과_없는_항목과_분석_중인_항목은_적용하지_않는다() {
        Screenshot mine = reviewable(me, "쿠폰", "제목", null, null, null);
        Screenshot theirs = reviewable(other, "쿠폰", "제목", null, null, null);
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req", BASE);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        long theirVersion = analysisResultRepository.findById(theirs.getId()).orElseThrow().versionToken();

        for (ReviewDecision foreign : List.of(
                new ReviewDecision(theirs.getId(), theirVersion, DraftAction.DELETE, null, "", "", null, null),
                new ReviewDecision(-1L, 1, DraftAction.DELETE, null, "", "", null, null),
                new ReviewDecision(analyzing.getId(), 1, DraftAction.DELETE, null, "", "", null, null))) {
            assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(
                    decision(item, DraftAction.ORGANIZE, item.categoryId(), ""), foreign)))
                    .isInstanceOf(ResultChangedException.class);
        }

        assertThat(mine.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(theirs.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(analyzing.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 다른_사용자의_카테고리로는_정리하지_않는다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(
                decision(item, DraftAction.ORGANIZE, category(other, "쿠폰").getId(), ""))))
                .isInstanceOf(com.chakchak.service.CategoryNotFoundException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 빈_요청과_스무_장을_넘는_요청과_중복은_거절한다() {
        Screenshot screenshot = reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        ReviewDecision one = decision(item, DraftAction.ORGANIZE, item.categoryId(), "");
        List<ReviewDecision> tooMany = new ArrayList<>();
        for (long i = 1; i <= 21; i++) {
            tooMany.add(new ReviewDecision(i, 1, DraftAction.DELETE, null, "", "", null, null));
        }

        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of())).isInstanceOf(ResultChangedException.class);
        assertThatThrownBy(() -> reviewService.apply(me.getId(), tooMany)).isInstanceOf(ResultChangedException.class);
        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(one, one)))
                .isInstanceOf(ResultChangedException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
    }

    @Test
    void 제목이_없거나_메모가_길면_거절하고_아무것도_바꾸지_않는다() {
        Screenshot screenshot = reviewable(me, "쿠폰", null, null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        Long category = item.categoryId();

        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(decision(item, DraftAction.ORGANIZE, category, ""))))
                .isInstanceOf(InvalidDraftException.class).hasMessageContaining("제목을 넣어 주세요");
        assertThatThrownBy(() -> reviewService.apply(me.getId(), List.of(new ReviewDecision(item.id(), item.version(),
                DraftAction.ORGANIZE, category, "제목", "가".repeat(1001), null, null))))
                .isInstanceOf(InvalidDraftException.class).hasMessageContaining("1000자");

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.getTitle()).isNull();
    }

    @Test
    void 화면에서_정리_적용을_누르면_반영하고_완료_화면으로_간다() throws Exception {
        Screenshot screenshot = reviewable(me, "쿠폰", "카페 쿠폰", "카페", null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        mockMvc.perform(apply(me, item, "ORGANIZE", item.categoryId(), "카페 쿠폰", "메모"))
                .andExpect(redirectedUrl("/ai/done"))
                .andExpect(flash().attribute("summary", new ApplySummary(1, 0, 0)));
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);

        // 같은 화면을 다시 보내면 안내하고 확인 화면으로 돌아간다.
        mockMvc.perform(apply(me, item, "ORGANIZE", item.categoryId(), "카페 쿠폰", "메모"))
                .andExpect(redirectedUrl("/ai/review"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void 완료_화면은_남긴_장수를_알리고_새로_열면_홈으로_보낸다() throws Exception {
        mockMvc.perform(get("/ai/done").flashAttr("summary", new ApplySummary(2, 0, 0)).with(user(me)))
                .andExpect(content().string(containsString("퍼키, 정리 끝!")));
        mockMvc.perform(get("/ai/done").flashAttr("summary", new ApplySummary(2, 1, 0)).with(user(me)))
                .andExpect(content().string(containsString("2장 정리했어요")))
                .andExpect(content().string(containsString("<b>1장</b>은 미정리에 남아 있어요.")));
        mockMvc.perform(get("/ai/done").with(user(me))).andExpect(redirectedUrl("/"));
    }

    @Test
    void 삭제를_적용하면_원본이_남는다고_안내한다() throws Exception {
        mockMvc.perform(get("/ai/done").flashAttr("summary", new ApplySummary(0, 0, 1)).with(user(me)))
                .andExpect(content().string(containsString("<b>원본은 남아</b> 있어요")));
    }

    @Test
    void 폴더를_빠뜨리면_목록으로_돌아가_알려_준다() throws Exception {
        reviewable(me, null, "AI 제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        mockMvc.perform(apply(me, item, "ORGANIZE", null, "AI 제목", ""))
                .andExpect(redirectedUrl("/ai/review"))
                .andExpect(flash().attribute("error", "폴더를 골라 주세요."));
    }

    @Test
    void 잘못된_요청은_거절하고_CSRF_없이는_받지_않는다() throws Exception {
        reviewable(me, "쿠폰", "제목", null, null, null);
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();

        mockMvc.perform(post("/ai/review/apply").param("item", item.id() + "_" + item.version())
                        .param("action-" + item.id(), "ORGANIZE").with(user(me)))
                .andExpect(status().isForbidden());
        // 알 수 없는 결정, 빠진 결정, 숫자가 아닌 값
        mockMvc.perform(post("/ai/review/apply").param("item", item.id() + "_" + item.version())
                        .param("action-" + item.id(), "UNKNOWN").with(user(me)).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/ai/review/apply").param("item", item.id() + "_" + item.version())
                        .with(user(me)).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/ai/review/apply").param("item", "abc").with(user(me)).with(csrf()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/ai/review/apply").with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/ai/review"));
    }

    @Test
    void 요청부터_분석_확인_적용까지_이어진다() {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(BASE);
        Screenshot screenshot = screenshot(me);
        when(ocrService.extract(any())).thenReturn("카페 할인 쿠폰\n유효기간 2026-12-31 까지\n아메리카노 2잔 4,500원");
        when(aiClassifier.classify(any())).thenReturn("""
                {"category":"쿠폰","title":"카페 할인 쿠폰","tags":["카페"],
                 "expiryDate":"2026-12-31","evidence":"유효기간 2026-12-31 까지"}
                """);

        List<AnalysisTask> tasks = analysisRequestService.request(me.getId(), List.of(screenshot.getId()), false).tasks();
        processService.process(tasks.getFirst().screenshotId(), tasks.getFirst().requestId());
        ReviewItem item = reviewService.open(me.getId()).items().getFirst();
        reviewService.apply(me.getId(), List.of(decision(item, DraftAction.ORGANIZE, item.categoryId(), "")));

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(screenshot.getTitle()).isEqualTo("카페 할인 쿠폰");
        assertThat(screenshot.getCategory().getName()).isEqualTo("쿠폰");
        assertThat(screenshot.getExtractedText()).contains("유효기간 2026-12-31 까지");
    }

    @Test
    void 분석에_실패한_항목은_확인_화면에_나오지_않고_직접_정리할_수_있다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req", BASE);
        screenshot.failAnalysis("req");
        analysisResultRepository.saveAndFlush(AnalysisResult.failed(screenshot, AnalysisFailureReason.AI_FAILED, BASE));

        assertThat(reviewService.open(me.getId()).items()).isEmpty();
        assertThat(screenshot.isSortable()).isTrue();
    }

    private MockHttpServletRequestBuilder apply(LoginUser loginUser, ReviewItem item, String action, Long categoryId,
                                                String title, String memo) {
        MockHttpServletRequestBuilder builder = post("/ai/review/apply")
                .param("item", item.id() + "_" + item.version())
                .param("action-" + item.id(), action)
                .param("title-" + item.id(), title)
                .param("memo-" + item.id(), memo)
                .with(user(loginUser)).with(csrf());
        if (categoryId != null) {
            builder.param("category-" + item.id(), categoryId.toString());
        }
        return builder;
    }

    private ReviewDecision decision(ReviewItem item, DraftAction action, Long categoryId, String memo) {
        return new ReviewDecision(item.id(), item.version(), action, categoryId, item.title(), memo, null, null);
    }

    /** 분석을 마쳐 검토 대기가 된 항목 */
    private Screenshot reviewable(LoginUser owner, String categoryName, String title, String tags, LocalDate expiry,
                                  String evidence) {
        Screenshot screenshot = screenshot(owner);
        Category category = categoryName == null ? null : category(owner, categoryName);
        AnalysisResult result = analysisResultRepository.saveAndFlush(AnalysisResult.suggested(
                screenshot, category, title, expiry, evidence, BASE.plusSeconds(sequence)));
        screenshot.reviewExisting(result);
        return screenshot;
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "review-" + number + ".png", "image/png",
                "review-" + number, null, BASE.plusSeconds(number)));
    }

    private Category category(LoginUser owner, String name) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).stream()
                .filter(category -> category.getName().equals(name)).findFirst().orElseThrow();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
