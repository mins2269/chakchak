package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.AnalysisRequestResult;
import com.chakchak.dto.AnalysisTask;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.service.AnalysisProcessService;
import com.chakchak.service.AnalysisRequestException;
import com.chakchak.service.AnalysisRequestService;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 트랜잭션 밖에서 실제로 커밋하며 동시에 실행한다. 다른 시험의 데이터와 섞이지 않도록 이메일을 'conc-'로 시작하게 하고,
 * 끝나면 그 사용자의 데이터를 모두 지운다.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AnalysisConcurrencyTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final String TEXT = "카페 할인 쿠폰\n유효기간 2026-12-31 까지\n아메리카노 2잔 4,500원";
    private static final String RESPONSE = """
            {"category":"쿠폰","title":"카페 할인 쿠폰","tags":["카페"],
             "expiryDate":"2026-12-31","evidence":"유효기간 2026-12-31 까지"}
            """;
    private static final String OWNED_BY_TEST = "(select id from users where email like 'conc-%')";

    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired AnalysisResultRepository analysisResultRepository;
    @Autowired AnalysisRequestService analysisRequestService;
    @Autowired AnalysisProcessService processService;
    @Autowired JdbcTemplate jdbcTemplate;

    Long userId;
    int sequence;

    @BeforeEach
    void setUp() {
        cleanUp();
        String email = "conc-" + System.nanoTime() + "@example.com";
        userService.signUp("sub-" + email, email);
        User user = userRepository.findAll().stream()
                .filter(found -> found.getEmail().startsWith("conc-")).findFirst().orElseThrow();
        user.agreeToAi(BASE);
        userRepository.saveAndFlush(user);
        userId = user.getId();
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from analysis_result where screenshot_id in "
                + "(select id from screenshot where user_id in " + OWNED_BY_TEST + ")");
        jdbcTemplate.update("delete from screenshot_tag where screenshot_id in "
                + "(select id from screenshot where user_id in " + OWNED_BY_TEST + ")");
        jdbcTemplate.update("delete from draft where screenshot_id in "
                + "(select id from screenshot where user_id in " + OWNED_BY_TEST + ")");
        jdbcTemplate.update("delete from screenshot where user_id in " + OWNED_BY_TEST);
        jdbcTemplate.update("delete from tag where user_id in " + OWNED_BY_TEST);
        jdbcTemplate.update("delete from category where user_id in " + OWNED_BY_TEST);
        jdbcTemplate.update("delete from persistent_logins where username like 'conc-%'");
        jdbcTemplate.update("delete from users where email like 'conc-%'");
    }

    @Test
    void 같은_항목을_동시에_요청해도_한_건만_분석을_시작한다() throws Exception {
        Screenshot screenshot = screenshot();

        List<Object> outcomes = runTogether(8, () -> analysisRequestService.request(userId, List.of(screenshot.getId()), false));

        List<AnalysisRequestResult> accepted = outcomes.stream()
                .filter(AnalysisRequestResult.class::isInstance).map(AnalysisRequestResult.class::cast).toList();
        List<Object> rejected = outcomes.stream().filter(outcome -> !(outcome instanceof AnalysisRequestResult)).toList();
        assertThat(accepted).hasSize(1);
        // 나머지는 모두 '이미 처리 중'으로 거절되고, 교착이나 잠금 시간 초과 같은 다른 오류는 없다.
        assertThat(rejected).hasSize(7).allSatisfy(outcome -> assertThat(outcome).isInstanceOf(AnalysisRequestException.class));

        ArgumentCaptor<List<AnalysisTask>> dispatched = ArgumentCaptor.captor();
        verify(analysisDispatcher, times(1)).dispatch(dispatched.capture());
        assertThat(dispatched.getValue()).hasSize(1);
        Screenshot saved = screenshotRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.ANALYZING);
        assertThat(saved.getAnalysisRequestId()).isEqualTo(dispatched.getValue().getFirst().requestId());
    }

    @Test
    void 겹치는_선택을_동시에_요청하면_한쪽만_받아들이고_다른_쪽은_아무것도_바꾸지_않는다() throws Exception {
        Screenshot a = screenshot();
        Screenshot shared = screenshot();
        Screenshot c = screenshot();
        List<Callable<Object>> requests = List.of(
                () -> analysisRequestService.request(userId, List.of(a.getId(), shared.getId()), false),
                () -> analysisRequestService.request(userId, List.of(shared.getId(), c.getId()), false));

        List<Object> outcomes = runTogether(requests);

        assertThat(outcomes.stream().filter(AnalysisRequestResult.class::isInstance)).hasSize(1);
        assertThat(outcomes.stream().filter(AnalysisRequestException.class::isInstance)).hasSize(1);
        List<ScreenshotStatus> statuses = List.of(a, shared, c).stream()
                .map(s -> screenshotRepository.findById(s.getId()).orElseThrow().getStatus()).toList();
        assertThat(statuses.stream().filter(status -> status == ScreenshotStatus.ANALYZING)).hasSize(2);
        assertThat(statuses.stream().filter(status -> status == ScreenshotStatus.UNORGANIZED)).hasSize(1);
        assertThat(statuses.get(1)).isEqualTo(ScreenshotStatus.ANALYZING);
        verify(analysisDispatcher, times(1)).dispatch(any());
    }

    @Test
    void 같은_요청을_동시에_처리해도_결과는_한_번만_저장한다() throws Exception {
        Screenshot screenshot = screenshot();
        screenshot.startAnalysis(null, "request-1", Instant.now());
        screenshotRepository.saveAndFlush(screenshot);
        // 두 처리가 모두 시작한 뒤에 글자를 읽게 해, 확실히 겹치게 한다.
        CyclicBarrier bothStarted = new CyclicBarrier(2);
        when(ocrService.extract(any())).thenAnswer(invocation -> {
            bothStarted.await(20, TimeUnit.SECONDS);
            return TEXT;
        });
        when(aiClassifier.classify(any())).thenReturn(RESPONSE);

        List<Object> outcomes = runTogether(2, () -> {
            processService.process(screenshot.getId(), "request-1");
            return "done";
        });

        assertThat(outcomes).containsExactly("done", "done");
        Screenshot saved = screenshotRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.REVIEW_PENDING);
        assertThat(saved.getAnalysisRequestId()).isNull();
        List<AnalysisResult> results = analysisResultRepository.findAllByScreenshotIdIn(List.of(screenshot.getId()));
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().isReusable()).isTrue();
        assertThat(results.getFirst().getTitle()).isEqualTo("카페 할인 쿠폰");
    }

    private List<Object> runTogether(int count, Callable<Object> action) throws Exception {
        List<Callable<Object>> actions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            actions.add(action);
        }
        return runTogether(actions);
    }

    /** 모든 작업을 같은 순간에 시작하고, 결과나 던진 예외를 모은다. */
    private List<Object> runTogether(List<Callable<Object>> actions) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(actions.size());
        CyclicBarrier start = new CyclicBarrier(actions.size());
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> action : actions) {
                futures.add(executor.submit(() -> {
                    start.await(20, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                try {
                    outcomes.add(future.get(60, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                }
            }
            return outcomes;
        } finally {
            executor.shutdownNow();
        }
    }

    private Screenshot screenshot() {
        int number = ++sequence;
        User user = userRepository.findById(userId).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "conc-" + System.nanoTime() + "-" + number + ".png",
                "image/png", "conc-" + System.nanoTime() + "-" + number, null, BASE.plusSeconds(number)));
    }
}
