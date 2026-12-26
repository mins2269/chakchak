package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.User;
import com.chakchak.dto.DraftRequest;
import com.chakchak.dto.SortItem;
import com.chakchak.dto.SortSession;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.SortService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class UserModeTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-11-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired SortService sortService;
    @Autowired CategoryService categoryService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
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
    void 입력을_임시_저장하고_스크린샷은_바꾸지_않는다() throws Exception {
        Screenshot screenshot = screenshot(me);
        Category category = category(me);

        save(me, screenshot, json(category.getId(), " 할인, ,Sale,sale ,커피 ", "  첫 줄\\r\\n둘째 줄  ", "ORGANIZE"))
                .andExpect(status().isNoContent());
        flushAndClear();

        Draft draft = draftRepository.findById(screenshot.getId()).orElseThrow();
        assertThat(draft.getCategory().getId()).isEqualTo(category.getId());
        assertThat(draft.getTags()).isEqualTo("할인,Sale,커피");
        assertThat(draft.getMemo()).isEqualTo("첫 줄\n둘째 줄");
        assertThat(draft.getAction()).isEqualTo(DraftAction.ORGANIZE);
        assertThat(screenshotRepository.findById(screenshot.getId()).orElseThrow()).satisfies(saved -> {
            assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
            assertThat(saved.getCategory()).isNull();
            assertThat(saved.getMemo()).isNull();
        });
    }

    @Test
    void 태그_제한을_넘으면_저장하지_않고_이전_입력을_남긴다() throws Exception {
        Screenshot screenshot = screenshot(me);
        save(me, screenshot, json(null, "a,b,c,d,e,f,g", null, "ORGANIZE")).andExpect(status().isNoContent());
        save(me, screenshot, json(null, "가".repeat(15), null, "ORGANIZE")).andExpect(status().isNoContent());

        save(me, screenshot, json(null, "a,b,c,d,e,f,g,h", null, "ORGANIZE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("태그는 7개까지 입력할 수 있습니다."));
        save(me, screenshot, json(null, "가".repeat(16), null, "ORGANIZE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("태그는 15자까지 입력할 수 있습니다."));
        save(me, screenshot, json(null, null, "가".repeat(1001), "ORGANIZE")).andExpect(status().isBadRequest());
        save(me, screenshot, json(null, null, null, "UNKNOWN")).andExpect(status().isBadRequest());
        save(me, screenshot, "{}").andExpect(status().isBadRequest());
        flushAndClear();

        assertThat(draftRepository.findById(screenshot.getId()).orElseThrow().getTags()).isEqualTo("가".repeat(15));
    }

    @Test
    void 입력을_모두_비우면_임시_저장을_지우고_나중에와_삭제_선택은_남긴다() throws Exception {
        Screenshot screenshot = screenshot(me);

        save(me, screenshot, json(null, "", " ", "ORGANIZE")).andExpect(status().isNoContent());
        assertThat(draftRepository.findById(screenshot.getId())).isEmpty();

        for (String action : List.of("LATER", "DELETE")) {
            save(me, screenshot, json(null, "", "", action)).andExpect(status().isNoContent());
            flushAndClear();
            assertThat(draftRepository.findById(screenshot.getId()).orElseThrow().getAction().name())
                    .isEqualTo(action);
        }
        save(me, screenshot, json(null, "", "", "ORGANIZE")).andExpect(status().isNoContent());
        flushAndClear();

        assertThat(draftRepository.findById(screenshot.getId())).isEmpty();
        // 선택만으로는 지우거나 옮기지 않는다.
        assertThat(screenshotRepository.findById(screenshot.getId()).orElseThrow().isLater()).isFalse();
    }

    @Test
    void 남의_스크린샷과_카테고리는_저장할_수_없다() throws Exception {
        Screenshot mine = screenshot(me);
        Screenshot theirs = screenshot(other);

        save(me, theirs, json(null, "태그", null, "DELETE")).andExpect(status().isNotFound());
        save(me, mine, json(category(other).getId(), null, null, "ORGANIZE")).andExpect(status().isNotFound());

        assertThat(draftRepository.count()).isZero();
    }

    @Test
    void 로그인과_CSRF_토큰이_필요하다() throws Exception {
        Screenshot screenshot = screenshot(me);
        String body = json(null, null, null, "DELETE");

        mockMvc.perform(put("/screenshots/{id}/draft", screenshot.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(body).with(user(me)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/screenshots/{id}/draft", screenshot.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(body).with(csrf()))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/sort")).andExpect(redirectedUrl("/login"));

        assertThat(draftRepository.count()).isZero();
    }

    @Test
    void 정리한_스크린샷은_대상이_아니고_분석_실패는_대상이다() throws Exception {
        Screenshot organized = screenshot(me);
        organized.organize(category(me));
        Screenshot failed = screenshot(me);
        screenshotRepository.flush();
        jdbcTemplate.update("update screenshot set status = 'ANALYSIS_FAILED' where id = ?", failed.getId());
        entityManager.clear();

        save(me, organized, json(null, null, null, "DELETE")).andExpect(status().isConflict());
        save(me, failed, json(null, null, null, "DELETE")).andExpect(status().isNoContent());
        assertThat(sortService.open(me.getId(), false).items()).extracting(SortItem::id)
                .containsExactly(failed.getId());
    }

    @Test
    void 나중에_항목도_미정리에_담고_본인_것만_보여준다() {
        Screenshot unorganized = screenshot(me);
        Screenshot later = screenshot(me);
        later.moveToLater();
        screenshot(other);

        assertThat(sortService.open(me.getId(), false).items()).extracting(SortItem::id)
                .containsExactly(unorganized.getId(), later.getId());
        assertThat(sortService.open(me.getId(), true).items()).extracting(SortItem::id)
                .containsExactly(later.getId());
    }

    @Test
    void 임시_저장한_것을_먼저_담아_50장을_오래된_순으로_보여준다() {
        List<Screenshot> all = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            all.add(screenshot(me));
        }
        // 가장 오래된 것과 가장 새것을 임시 저장한다.
        for (Screenshot drafted : List.of(all.get(0), all.get(59))) {
            sortService.saveDraft(me.getId(), drafted.getId(),
                    new DraftRequest(null, null, "메모", DraftAction.ORGANIZE, null, null));
        }

        SortSession session = sortService.open(me.getId(), false);

        List<Long> expected = new ArrayList<>(all.subList(0, 49).stream().map(Screenshot::getId).toList());
        expected.add(all.get(59).getId());
        assertThat(session.items()).extracting(SortItem::id).containsExactlyElementsOf(expected);
        assertThat(session.targetCount()).isEqualTo(60);
        assertThat(session.draftedCount()).isEqualTo(2);
        // 임시 저장하지 않은 첫 항목부터 이어서 한다.
        assertThat(session.startIndex()).isEqualTo(1);
    }

    @Test
    void 화면에_촬영일과_임시_저장한_입력을_보여주고_제목_입력은_없다() throws Exception {
        Screenshot screenshot = screenshot(me);
        sortService.saveDraft(me.getId(), screenshot.getId(),
                new DraftRequest(category(me).getId(), "a,b", "<b>메모</b>", DraftAction.LATER, null, null));
        flushAndClear();

        mockMvc.perform(get("/sort").with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("촬영일 " + screenshot.getTakenOn())))
                .andExpect(content().string(containsString("value=\"a, b\"")))
                .andExpect(content().string(containsString("&lt;b&gt;메모&lt;/b&gt;")))
                .andExpect(content().string(containsString("data-action=\"LATER\"")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern(
                        "(?s).*value=\"" + category(me).getId() + "\"\\s+checked=\"checked\".*")))
                .andExpect(content().string(not(containsString("제목"))));
    }

    @Test
    void 태그와_메모는_아래_창에서_입력하고_선택_해제_칩과_안내_문구는_없다() throws Exception {
        Screenshot screenshot = screenshot(me);

        mockMvc.perform(get("/sort").with(user(me)))
                .andExpect(content().string(containsString("폴더 선택")))
                .andExpect(content().string(containsString("id=\"note-" + screenshot.getId() + "\"")))
                .andExpect(content().string(containsString("태그·메모 추가")))
                .andExpect(content().string(containsString("data-stop-url=\"/?stopped=true\"")))
                .andExpect(content().string(not(containsString("선택 해제"))))
                .andExpect(content().string(not(containsString("중단해도"))));
    }

    @Test
    void 중단하고_홈으로_오면_이어서_할_수_있다고_알린다() throws Exception {
        mockMvc.perform(get("/").param("stopped", "true").with(user(me)))
                .andExpect(content().string(containsString("임시 저장했어요. 이어서 정리할 수 있어요.")));
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(not(containsString("이어서 정리할 수 있어요"))));
    }

    @Test
    void 대상이_없으면_안내한다() throws Exception {
        mockMvc.perform(get("/sort").param("later", "true").with(user(me)))
                .andExpect(content().string(containsString("정리할 스크린샷이 없습니다.")));
    }

    @Test
    void 카테고리를_지우면_임시_저장의_선택만_비운다() {
        Category category = category(me);
        Screenshot withMemo = screenshot(me);
        Screenshot categoryOnly = screenshot(me);
        sortService.saveDraft(me.getId(), withMemo.getId(),
                new DraftRequest(category.getId(), null, "메모", DraftAction.ORGANIZE, null, null));
        sortService.saveDraft(me.getId(), categoryOnly.getId(),
                new DraftRequest(category.getId(), null, null, DraftAction.ORGANIZE, null, null));
        flushAndClear();

        categoryService.delete(me.getId(), category.getId());
        flushAndClear();

        Draft kept = draftRepository.findById(withMemo.getId()).orElseThrow();
        assertThat(kept.getCategory()).isNull();
        assertThat(kept.getMemo()).isEqualTo("메모");
        assertThat(draftRepository.findById(categoryOnly.getId())).isEmpty();
    }

    @Test
    void 임시_저장의_카테고리_외래키는_SET_NULL이다() {
        assertThat(jdbcTemplate.queryForObject("""
                select r.delete_rule from information_schema.referential_constraints r
                join information_schema.key_column_usage k
                  on k.constraint_schema = r.constraint_schema and k.constraint_name = r.constraint_name
                where r.constraint_schema = database() and k.table_name = 'draft' and k.column_name = 'category_id'
                """, String.class)).isEqualTo("SET NULL");
    }

    private ResultActions save(LoginUser loginUser, Screenshot screenshot, String body) throws Exception {
        return mockMvc.perform(put("/screenshots/{id}/draft", screenshot.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(user(loginUser))
                .with(csrf()));
    }

    /** 문자열은 JSON 안에 그대로 넣으므로 이스케이프한 형태로 전달한다. */
    private String json(Long categoryId, String tags, String memo, String action) {
        return "{\"categoryId\":%s,\"tags\":%s,\"memo\":%s,\"action\":\"%s\"}"
                .formatted(categoryId, quote(tags), quote(memo), action);
    }

    private String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private Screenshot screenshot(LoginUser owner) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "mode-" + number + ".png", "image/png",
                "mode-" + number, null, BASE.plusSeconds(number)));
    }

    private Category category(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
