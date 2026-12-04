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
import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.dto.SearchItem;
import com.chakchak.dto.SearchResult;
import com.chakchak.dto.TextPart;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.DeleteService;
import com.chakchak.service.SearchService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/** 스크린샷 검색 */
@ExtendWith(OutputCaptureExtension.class)
class SearchTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-11-01T03:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired SearchService searchService;
    @Autowired DeleteService deleteService;
    @Autowired EntityManager entityManager;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("search@example.com");
        other = signUp("search-other@example.com");
        agree(me);
        agree(other);
    }

    @Test
    void 제목_추출_글자_태그_메모에서_찾고_본인의_것만_나온다() {
        Screenshot title = screenshot(me, "title", "치킨 교환권", null, null);
        Screenshot text = screenshot(me, "extractedText", null, "행복 치킨 2만원", null);
        Screenshot memo = screenshot(me, "memo", null, null, "치킨 먹을 날");
        Screenshot tagged = screenshot(me, "tag", null, null, null);
        tag(tagged, "치킨집");
        screenshot(me, "none", "피자", "피자", "피자");
        Screenshot theirs = screenshot(other, "theirs", "치킨", "치킨", "치킨");
        tag(theirs, "치킨");

        assertThat(ids(me, "치킨"))
                .containsExactlyInAnyOrder(title.getId(), text.getId(), memo.getId(), tagged.getId());
        assertThat(ids(other, "치킨")).containsExactly(theirs.getId());
    }

    @Test
    void 여러_단어는_모두_있는_것만_찾고_대소문자를_무시한다() {
        Screenshot both = screenshot(me, "title", "Starbucks Coupon", "아메리카노", null);
        screenshot(me, "title", "starbucks 영수증", null, null);

        assertThat(ids(me, "  STARBUCKS   아메리 ")).containsExactly(both.getId());
        assertThat(ids(me, "starbucks")).hasSize(2);
        assertThat(ids(me, "starbucks 라떼")).isEmpty();
    }

    @Test
    void LIKE_특수문자는_일반_글자로_찾는다() {
        Screenshot percent = screenshot(me, "memo", null, null, "50% 할인");
        Screenshot underscore = screenshot(me, "memo", null, null, "file_name");
        Screenshot bang = screenshot(me, "memo", null, null, "마감!! 임박");
        Screenshot slash = screenshot(me, "memo", null, null, "a\\b");
        screenshot(me, "memo", null, null, "5000원 filename");

        assertThat(ids(me, "0%")).containsExactly(percent.getId());
        assertThat(ids(me, "%%")).isEmpty();
        assertThat(ids(me, "e_n")).containsExactly(underscore.getId());
        assertThat(ids(me, "__")).isEmpty();
        assertThat(ids(me, "!!")).containsExactly(bang.getId());
        assertThat(ids(me, "a\\b")).containsExactly(slash.getId());
    }

    @Test
    void 정리_상태와_상관없이_찾고_삭제한_것은_빼며_촬영일_최신순이다() {
        Screenshot unorganized = screenshot(me, "memo", null, null, "쿠폰 하나");
        Screenshot later = screenshot(me, "memo", null, null, "쿠폰 둘");
        later.moveToLater();
        Screenshot analyzing = screenshot(me, "memo", null, null, "쿠폰 셋");
        analyzing.startAnalysis(null, "req", BASE);
        Screenshot organized = screenshot(me, "memo", null, null, "쿠폰 넷");
        organized.organize(coupon(me));
        Screenshot deleted = screenshot(me, "memo", null, null, "쿠폰 다섯");
        entityManager.flush();
        deleteService.delete(me.getId(), deleted.getId());
        entityManager.flush();

        SearchResult result = searchService.search(me.getId(), "쿠폰");

        assertThat(result.items()).extracting(SearchItem::id)
                .containsExactly(organized.getId(), analyzing.getId(), later.getId(), unorganized.getId());
        assertThat(result.items()).extracting(SearchItem::folder).containsExactly("쿠폰", "미정리", "나중에", "미정리");
    }

    @Test
    void AI에_동의하지_않으면_추출_글자는_찾지_않고_안내한다() throws Exception {
        Screenshot text = screenshot(me, "extractedText", null, "비밀 문구", null);
        Screenshot memo = screenshot(me, "memo", null, "비밀 문구", "문구 메모");
        ReflectionTestUtils.setField(userRepository.findById(me.getId()).orElseThrow(), "aiAgreedAt", null);
        entityManager.flush();

        SearchResult result = searchService.search(me.getId(), "문구");

        assertThat(result.textExcluded()).isTrue();
        assertThat(result.items()).extracting(SearchItem::id).containsExactly(memo.getId()).doesNotContain(text.getId());
        assertThat(result.items().getFirst().snippet()).extracting(TextPart::text).doesNotContain("비밀 ");
        mockMvc.perform(post("/search/results").with(user(me)).with(csrf()).param("q", "비밀"))
                .andExpect(content().string(containsString("AI 분석에 동의하면 사진 속 글자도 찾을 수 있어요.")))
                .andExpect(content().string(containsString("찾는 스크린샷이 없어요.")));
    }

    @Test
    void 짧은_검색어는_찾지_않고_50개를_넘으면_알린다() {
        for (int i = 0; i < 51; i++) {
            screenshot(me, "memo", null, null, "반복 " + i);
        }

        assertThat(searchService.search(me.getId(), "").searched()).isFalse();
        assertThat(searchService.search(me.getId(), " 반 ").searched()).isFalse();
        SearchResult result = searchService.search(me.getId(), "반복");
        assertThat(result.items()).hasSize(50);
        assertThat(result.tooMany()).isTrue();
        assertThat(searchService.search(me.getId(), "반복 50").tooMany()).isFalse();
    }

    @Test
    void 일치한_글자를_굵게_하고_앞뒤_20자를_보여준다() throws Exception {
        String text = "가".repeat(30) + "치킨" + "나".repeat(30);
        screenshot(me, "extractedText", "<b>오늘</b> 점심", text, null);

        SearchItem item = searchService.search(me.getId(), "치킨 오늘").items().getFirst();

        assertThat(item.snippet()).containsExactly(new TextPart("…", false), new TextPart("가".repeat(20), false),
                new TextPart("치킨", true), new TextPart("나".repeat(20), false), new TextPart("…", false));
        assertThat(item.title()).contains(new TextPart("오늘", true));
        mockMvc.perform(post("/search/results").with(user(me)).with(csrf()).param("q", "치킨 오늘"))
                .andExpect(content().string(containsString("<b>치킨</b>")))
                .andExpect(content().string(containsString("&lt;b&gt;<b>오늘</b>&lt;/b&gt; 점심")))
                .andExpect(content().string(containsString("?from=search")));
    }

    @Test
    void 화면은_로그인과_CSRF가_필요하고_검색어를_로그에_남기지_않는다(CapturedOutput output) throws Exception {
        screenshot(me, "extractedText", null, "로그에남으면안되는글자", null);
        mockMvc.perform(get("/search")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/search/results").with(user(me)).param("q", "쿠폰")).andExpect(status().isForbidden());
        mockMvc.perform(get("/search").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("제목, 사진 속 글자, 태그, 메모에서 찾아요.")))
                .andExpect(content().string(containsString("무엇을 찾으세요? 예: 치킨 쿠폰")))
                .andExpect(content().string(containsString("class=\"top-fill\"")))
                .andExpect(content().string(containsString("class=\"tabbar\"")));
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("class=\"search-entry\" href=\"/search\"")));

        mockMvc.perform(post("/search").with(user(me)).with(csrf()).param("q", "로그에남으면"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"로그에남으면\"")));
        assertThat(output.getAll()).doesNotContain("로그에남으면");
    }

    @Test
    void 검색에서_연_상세는_검색으로_돌아간다() throws Exception {
        Screenshot screenshot = screenshot(me, "memo", null, null, "메모");

        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId()).param("from", "search").with(user(me)))
                .andExpect(content().string(containsString("href=\"/search#return\"")))
                .andExpect(content().string(not(containsString("‹ 보관함"))));
        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("‹ 보관함")))
                .andExpect(content().string(not(containsString("search-back"))));
        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId()).param("from", "search").with(user(other)))
                .andExpect(status().isNotFound());
    }

    private List<Long> ids(LoginUser owner, String query) {
        entityManager.flush();
        return searchService.search(owner.getId(), query).items().stream().map(SearchItem::id).toList();
    }

    /** 올린 순서대로 촬영일이 하루씩 늦다. */
    private Screenshot screenshot(LoginUser owner, String label, String title, String text, String memo) {
        int number = ++sequence;
        User user = userRepository.findById(owner.getId()).orElseThrow();
        Screenshot screenshot = Screenshot.upload(user, label + "-" + number + ".png", "image/png",
                "search-" + number, null, BASE.plusSeconds(86_400L * number));
        ReflectionTestUtils.setField(screenshot, "title", title);
        ReflectionTestUtils.setField(screenshot, "extractedText", text);
        ReflectionTestUtils.setField(screenshot, "memo", memo);
        entityManager.persist(screenshot);
        entityManager.flush();
        return screenshot;
    }

    private void tag(Screenshot screenshot, String name) {
        Tag tag = Tag.create(screenshot.getUser(), name);
        entityManager.persist(tag);
        @SuppressWarnings("unchecked")
        java.util.Set<Tag> tags = (java.util.Set<Tag>) ReflectionTestUtils.getField(screenshot, "tags");
        tags.add(tag);
        entityManager.flush();
    }

    private Category coupon(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private void agree(LoginUser owner) {
        userRepository.findById(owner.getId()).orElseThrow().agreeToAi(BASE);
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
