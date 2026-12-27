package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.domain.AnalysisFailureReason;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.AnalysisRetryNotAllowedException;
import com.chakchak.domain.Category;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** AI 분석의 상태 전이와 분석 결과 규칙 */
class AnalysisDomainTests extends IntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");

    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired CategoryService categoryService;
    @Autowired DeleteService deleteService;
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
    void 분석을_시작하면_분석_중이_되고_나중에를_해제한다() {
        Screenshot screenshot = screenshot(me);
        screenshot.moveToLater();

        screenshot.startAnalysis(null, "req-1", NOW);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(screenshot.isLater()).isFalse();
        assertThat(screenshot.getCategory()).isNull();
        assertThat(screenshot.getAnalysisRequestId()).isEqualTo("req-1");
        assertThat(screenshot.getAnalysisRequestedAt()).isEqualTo(NOW);
        assertThat(screenshot.getRetryCount()).isZero();
    }

    @Test
    void 분석_중이거나_정리를_마친_항목은_분석을_시작할_수_없다() {
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req-1", NOW);
        Screenshot organized = screenshot(me);
        organized.organize(category(me));

        assertThatThrownBy(() -> analyzing.startAnalysis(null, "req-2", NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> organized.startAnalysis(null, "req-2", NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> screenshot(me).startAnalysis(null, " ", NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 실패하면_재시도는_한_번만_할_수_있다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);
        screenshot.failAnalysis("req-1");
        AnalysisResult failure = failure(screenshot, AnalysisFailureReason.AI_FAILED);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
        assertThat(screenshot.getAnalysisRequestId()).isNull();
        assertThat(screenshot.getRetryCount()).isZero();

        screenshot.startAnalysis(failure, "req-2", NOW);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
        screenshot.failAnalysis("req-2");
        failure.fail(AnalysisFailureReason.AI_FAILED, NOW);

        assertThatThrownBy(() -> screenshot.startAnalysis(failure, "req-3", NOW))
                .isInstanceOf(AnalysisRetryNotAllowedException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
    }

    @Test
    void 글자가_없어_실패한_항목은_재시도할_수_없다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);
        screenshot.failAnalysis("req-1");
        AnalysisResult failure = failure(screenshot, AnalysisFailureReason.NO_TEXT);

        assertThat(failure.isRetryable()).isFalse();
        assertThatThrownBy(() -> screenshot.startAnalysis(failure, "req-2", NOW))
                .isInstanceOf(AnalysisRetryNotAllowedException.class);
        assertThat(screenshot.getRetryCount()).isZero();
    }

    @Test
    void 실패한_뒤_나중에로_보냈다_다시_AI로_보내도_재시도로_센다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);
        screenshot.failAnalysis("req-1");
        AnalysisResult failure = failure(screenshot, AnalysisFailureReason.AI_FAILED);

        screenshot.moveToLater();
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.isLater()).isTrue();
        assertThat(screenshot.getRetryCount()).isZero();
        assertThat(failure.isFailure()).isTrue();

        screenshot.startAnalysis(failure, "req-2", NOW);
        assertThat(screenshot.getRetryCount()).isEqualTo(1);
        assertThat(screenshot.isLater()).isFalse();
    }

    @Test
    void 기존_제안이_있으면_분석하지_않고_검토_대기로_올린다() {
        Screenshot screenshot = screenshot(me);
        screenshot.moveToLater();
        AnalysisResult suggestion = suggestion(screenshot, category(me));

        assertThat(suggestion.isReusable()).isTrue();
        assertThatThrownBy(() -> screenshot.startAnalysis(suggestion, "req-1", NOW))
                .isInstanceOf(IllegalStateException.class);

        screenshot.reviewExisting(suggestion);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.isLater()).isFalse();
        assertThat(screenshot.getAnalysisRequestId()).isNull();
        assertThatThrownBy(() -> screenshot(me).reviewExisting(null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 이전_요청의_늦은_응답은_받아들이지_않는다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);

        assertThat(screenshot.isCurrentAnalysis("req-1")).isTrue();
        assertThat(screenshot.isCurrentAnalysis("old-request")).isFalse();
        assertThat(screenshot.isCurrentAnalysis(null)).isFalse();
        assertThatThrownBy(() -> screenshot.finishAnalysis("old-request")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> screenshot.failAnalysis("old-request")).isInstanceOf(IllegalStateException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);

        screenshot.finishAnalysis("req-1");

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(screenshot.isCurrentAnalysis("req-1")).isFalse();
        assertThatThrownBy(() -> screenshot.finishAnalysis("req-1")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 분석_중에는_정리하거나_나중에로_보낼_수_없다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);

        assertThatThrownBy(() -> screenshot.organize(category(me))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(screenshot::moveToLater).isInstanceOf(IllegalStateException.class);
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
    }

    @Test
    void 검토_대기에서_나중에로_보내도_제안은_적용하지_않고_남는다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult suggestion = suggestion(screenshot, category(me));
        screenshot.reviewExisting(suggestion);

        screenshot.moveToLater();

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(screenshot.isLater()).isTrue();
        assertThat(screenshot.getCategory()).isNull();
        assertThat(suggestion.isReusable()).isTrue();
    }

    @Test
    void 정리_적용하면_제안에_적용_시각을_남기고_다시_적용할_수_없다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult suggestion = suggestion(screenshot, category(me));
        screenshot.reviewExisting(suggestion);

        screenshot.organize(category(me));
        suggestion.markApplied(NOW);

        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
        assertThat(suggestion.isApplied()).isTrue();
        assertThat(suggestion.isReusable()).isFalse();
        assertThatThrownBy(() -> suggestion.markApplied(NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> failure(screenshot(me), AnalysisFailureReason.AI_FAILED).markApplied(NOW))
                .isInstanceOf(IllegalStateException.class);
        // 정리를 마친 스크린샷의 기록은 새 분석으로 바꾸지 않는다.
        assertThatThrownBy(() -> suggestion.fail(AnalysisFailureReason.AI_FAILED, NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 정리를_마쳤다_미정리로_돌아온_항목은_옛_결과를_새_분석이_대체한다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult old = suggestion(screenshot, category(me));
        screenshot.reviewExisting(old);
        screenshot.organize(category(me));
        old.markApplied(NOW);

        // 카테고리 삭제로 '나중에'가 된 경우
        screenshot.moveToLater();
        screenshot.startAnalysis(old, "req-1", NOW);
        old.fail(AnalysisFailureReason.AI_FAILED, NOW);

        assertThat(screenshot.getRetryCount()).isZero();
        assertThat(old.isApplied()).isFalse();
        assertThat(old.isFailure()).isTrue();
    }

    @Test
    void 분석_중이거나_검토_대기인_항목만_미정리로_되돌린다() {
        Screenshot analyzing = screenshot(me);
        analyzing.startAnalysis(null, "req-1", NOW);
        Screenshot reviewing = screenshot(me);
        reviewing.reviewExisting(suggestion(reviewing, null));
        Screenshot failed = screenshot(me);
        failed.startAnalysis(null, "req-2", NOW);
        failed.failAnalysis("req-2");

        analyzing.discardAnalysis();
        reviewing.discardAnalysis();
        failed.discardAnalysis();

        assertThat(analyzing.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(analyzing.getAnalysisRequestId()).isNull();
        assertThat(reviewing.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(failed.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
    }

    @Test
    void 시간이_지난_분석은_멈춘_것으로_본다() {
        Screenshot screenshot = screenshot(me);
        screenshot.startAnalysis(null, "req-1", NOW);
        Duration limit = Duration.ofMinutes(15);

        assertThat(screenshot.isAnalysisStalled(NOW.plus(Duration.ofMinutes(14)), limit)).isFalse();
        assertThat(screenshot.isAnalysisStalled(NOW.plus(limit), limit)).isTrue();
        assertThat(screenshot(me).isAnalysisStalled(NOW.plus(limit), limit)).isFalse();

        // 이후 정상적으로 실패 처리할 수 있다.
        screenshot.failAnalysis(screenshot.getAnalysisRequestId());
        assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.ANALYSIS_FAILED);
    }

    @Test
    void 추출_글자는_원문을_저장하고_길면_앞부분만_남긴다() {
        Screenshot screenshot = screenshot(me);

        screenshot.recordExtractedText("  쿠폰 12/31까지  ");
        assertThat(screenshot.getExtractedText()).isEqualTo("쿠폰 12/31까지");

        screenshot.recordExtractedText("😀".repeat(Screenshot.EXTRACTED_TEXT_MAX_LENGTH + 5));
        assertThat(screenshot.getExtractedText().codePointCount(0, screenshot.getExtractedText().length()))
                .isEqualTo(Screenshot.EXTRACTED_TEXT_MAX_LENGTH);

        screenshot.recordExtractedText("   ");
        assertThat(screenshot.getExtractedText()).isNull();
        screenshot.recordExtractedText("글자");
        screenshot.clearExtractedText();
        assertThat(screenshot.getExtractedText()).isNull();
    }

    @Test
    void 제안은_규칙에_맞게_정리해서_저장한다() {
        Screenshot screenshot = screenshot(me);

        AnalysisResult result = AnalysisResult.suggested(screenshot, category(me), "  카페 쿠폰  ", LocalDate.of(2026, 12, 31), " 12월 31일까지 사용 ", NOW);

        assertThat(result.getTitle()).isEqualTo("카페 쿠폰");
        // AI 태그는 저장하지 않는다.
        assertThat(result.getTags()).isNull();
        assertThat(result.getEvidence()).isEqualTo("12월 31일까지 사용");
        assertThat(result.getExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(result.isFailure()).isFalse();

        AnalysisResult empty = AnalysisResult.suggested(screenshot(me), null, " ", null, null, NOW);
        assertThat(empty.getTitle()).isNull();
    }

    @Test
    void 예전에_저장한_제안_태그는_다시_분석하거나_실패해도_지우지_않는다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult result = analysisResultRepository.saveAndFlush(suggestion(screenshot, category(me)));
        jdbcTemplate.update("update analysis_result set tags = '예전,태그' where screenshot_id = ?", screenshot.getId());
        entityManager.refresh(result);

        result.suggest(null, "새 제목", null, null, NOW);
        assertThat(result.getTags()).isEqualTo("예전,태그");
        result.fail(AnalysisFailureReason.AI_FAILED, NOW);
        assertThat(result.getTags()).isEqualTo("예전,태그");
    }

    @Test
    void 규칙에_어긋난_제안은_저장하지_않고_이전_내용을_남긴다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult result = suggestion(screenshot, category(me));

        assertThatThrownBy(() -> result.suggest(category(me), "새 제목", LocalDate.of(2026, 12, 31), null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result.suggest(category(me), "가".repeat(201), null, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result.suggest(category(me), "제목", null, "가".repeat(1001), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result.suggest(category(other), "제목", null, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(result.getTitle()).isEqualTo("기존 제목");
        assertThat(result.getCategory().getId()).isEqualTo(category(me).getId());
    }

    @Test
    void 동의_철회로_근거_문장만_지워도_적용한_제안은_남는다() {
        Screenshot screenshot = screenshot(me);
        AnalysisResult result = suggestion(screenshot, category(me));
        result.markApplied(NOW);

        result.discardEvidence();

        assertThat(result.getEvidence()).isNull();
        assertThat(result.getTitle()).isEqualTo("기존 제목");
        assertThat(result.isApplied()).isTrue();
    }

    @Test
    void AI_동의는_처음_동의한_시각을_유지한다() {
        User user = userRepository.findById(me.getId()).orElseThrow();
        assertThat(user.hasAgreedToAi()).isFalse();

        user.agreeToAi(NOW);
        user.agreeToAi(NOW.plusSeconds(60));

        assertThat(user.hasAgreedToAi()).isTrue();
        assertThat(user.getAiAgreedAt()).isEqualTo(NOW);
    }

    @Test
    void 분석_결과를_저장하고_다시_읽는다() {
        Screenshot screenshot = screenshot(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(screenshot, category(me), "제목",
                LocalDate.of(2026, 12, 31), "근거", NOW));
        flushAndClear();

        AnalysisResult saved = analysisResultRepository.findById(screenshot.getId()).orElseThrow();

        assertThat(saved.getCategory().getId()).isEqualTo(category(me).getId());
        assertThat(saved.getExpiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.isReusable()).isTrue();
    }

    @Test
    void 스크린샷을_삭제하면_분석_결과도_함께_지운다() {
        Screenshot screenshot = screenshot(me);
        analysisResultRepository.saveAndFlush(failureOf(screenshot));
        flushAndClear();

        deleteService.delete(me.getId(), screenshot.getId());
        flushAndClear();

        assertThat(analysisResultRepository.findById(screenshot.getId())).isEmpty();
        assertThat(screenshotRepository.findById(screenshot.getId())).isEmpty();
    }

    @Test
    void 카테고리를_삭제하면_제안은_해당_없음이_되고_결과는_남는다() {
        Category category = categoryRepository.findAllByUserIdOrderById(me.getId()).get(1);
        Screenshot screenshot = screenshot(me);
        analysisResultRepository.saveAndFlush(AnalysisResult.suggested(screenshot, category, "제목", null, null, NOW));
        flushAndClear();

        categoryService.delete(me.getId(), category.getId());
        flushAndClear();

        AnalysisResult kept = analysisResultRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(kept.getCategory()).isNull();
        assertThat(kept.getTitle()).isEqualTo("제목");
    }

    @Test
    void 분석_결과의_카테고리_외래키는_SET_NULL이다() {
        assertThat(jdbcTemplate.queryForObject("""
                select r.delete_rule from information_schema.referential_constraints r
                join information_schema.key_column_usage k
                  on k.constraint_schema = r.constraint_schema and k.constraint_name = r.constraint_name
                where r.constraint_schema = database() and k.table_name = 'analysis_result'
                  and k.column_name = 'category_id'
                """, String.class)).isEqualTo("SET NULL");
    }

    private AnalysisResult failureOf(Screenshot screenshot) {
        return AnalysisResult.failed(screenshot, AnalysisFailureReason.AI_FAILED, NOW);
    }

    private AnalysisResult failure(Screenshot screenshot, AnalysisFailureReason reason) {
        return AnalysisResult.failed(screenshot, reason, NOW);
    }

    private AnalysisResult suggestion(Screenshot screenshot, Category category) {
        return AnalysisResult.suggested(screenshot, category, "기존 제목", null, null, NOW);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "analysis-" + number + ".png", "image/png",
                "analysis-" + number, null, NOW.plusSeconds(number)));
    }

    private Category category(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
