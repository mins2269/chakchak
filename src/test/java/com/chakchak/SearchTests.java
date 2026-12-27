package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.chakchak.service.CategoryNotFoundException;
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

        SearchResult result = search(me, "쿠폰");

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

        SearchResult result = search(me, "문구");

        assertThat(result.textExcluded()).isTrue();
        assertThat(result.items()).extracting(SearchItem::id).containsExactly(memo.getId()).doesNotContain(text.getId());
        assertThat(result.items().getFirst().snippet()).extracting(TextPart::text).doesNotContain("비밀 ");
        mockMvc.perform(post("/search/results").with(user(me)).with(csrf()).param("q", "비밀"))
                .andExpect(content().string(containsString("찾는 <b>사진</b>이 없어요")))
                .andExpect(content().string(containsString("사진 속 글자는 <b>퍼키가 정리한 사진</b>만 찾아요")))
                .andExpect(content().string(not(containsString("<b>AI 분석에 동의</b>"))));
    }

    @Test
    void 짧은_검색어는_찾지_않고_50개를_넘으면_알린다() {
        for (int i = 0; i < 51; i++) {
            screenshot(me, "memo", null, null, "반복 " + i);
        }

        assertThat(search(me, "").searched()).isFalse();
        assertThat(search(me, " 반 ").searched()).isFalse();
        SearchResult result = search(me, "반복");
        assertThat(result.items()).hasSize(50);
        assertThat(result.tooMany()).isTrue();
        assertThat(search(me, "반복 50").tooMany()).isFalse();
    }

    @Test
    void 일치한_곳을_찾고_결과는_제목과_태그_없이_사진만_보여준다() throws Exception {
        String text = "가".repeat(30) + "치킨" + "나".repeat(30);
        Screenshot screenshot = screenshot(me, "extractedText", "숨은 제목", text, "<b>메모</b>");

        SearchItem item = search(me, "치킨").items().getFirst();

        assertThat(item.snippet()).containsExactly(new TextPart("…", false), new TextPart("가".repeat(20), false),
                new TextPart("치킨", true), new TextPart("나".repeat(20), false), new TextPart("…", false));
        assertThat(item.tags()).isEmpty();
        results(me, "치킨", null)
                .andExpect(content().string(containsString("class=\"shots\"")))
                .andExpect(content().string(containsString("/screenshots/" + screenshot.getId() + "/thumbnail")))
                .andExpect(content().string(containsString("?from=search")))
                .andExpect(content().string(not(containsString("치킨나"))))
                .andExpect(content().string(not(containsString("숨은 제목"))));
        // 제목은 계속 찾는다.
        assertThat(ids(me, "숨은")).containsExactly(screenshot.getId());
    }

    @Test
    void 메모나_글자에_없으면_태그를_샵을_붙여_보여주고_검색어의_샵은_무시한다() {
        Screenshot screenshot = screenshot(me, "tag", "쿠폰 제목", null, null);
        tag(screenshot, "#할인");
        tag(screenshot, "여행");

        SearchItem item = search(me, "#여행").items().getFirst();

        assertThat(item.snippet()).isEmpty();
        assertThat(item.tags()).containsExactly(new TextPart("#할인 #", false), new TextPart("여행", true));
        assertThat(ids(me, "#할인")).containsExactly(screenshot.getId());
        assertThat(search(me, "#할").searched()).isFalse();
        assertThat(search(me, "# #").searched()).isFalse();
    }

    @Test
    void 폴더_이름으로_찾고_폴더_칩은_그_안에서만_찾는다() {
        Category coupon = coupon(me);
        Category study = categoryRepository.findAllByUserIdOrderById(me.getId()).get(2);
        Screenshot first = screenshot(me, "none", null, null, null);
        first.organize(coupon);
        Screenshot second = screenshot(me, "memo", null, null, "시험 범위");
        second.organize(coupon);
        Screenshot studied = screenshot(me, "memo", null, null, "시험 일정");
        studied.organize(study);
        Screenshot loose = screenshot(me, "memo", null, null, "시험");
        Screenshot theirs = screenshot(other, "none", null, null, null);
        theirs.organize(coupon(other));
        entityManager.flush();

        assertThat(ids(me, "쿠폰")).containsExactly(second.getId(), first.getId());
        assertThat(ids(me, "쿠폰 시험")).containsExactly(second.getId());
        assertThat(ids(me, "시험")).containsExactly(loose.getId(), studied.getId(), second.getId());
        assertThat(searchService.search(me.getId(), "시험", study.getId()).items())
                .extracting(SearchItem::id).containsExactly(studied.getId());
        // 검색어가 없거나 짧아도 폴더만 고르면 그 폴더를 보여준다.
        for (String query : new String[] {"", "시"}) {
            SearchResult browsed = searchService.search(me.getId(), query, coupon.getId());
            assertThat(browsed.searched()).isTrue();
            assertThat(browsed.items()).extracting(SearchItem::id).containsExactly(second.getId(), first.getId());
        }
        assertThatThrownBy(() -> searchService.search(me.getId(), "", coupon(other).getId()))
                .isInstanceOf(CategoryNotFoundException.class);
        assertThatThrownBy(() -> searchService.search(me.getId(), "시험", -1L))
                .isInstanceOf(CategoryNotFoundException.class);
    }

    @Test
    void 폴더_안에서도_50개까지이고_미동의면_추출_글자를_뺀다() throws Exception {
        Category coupon = coupon(me);
        for (int i = 0; i < 51; i++) {
            screenshot(me, "many", null, "숨은 글자", null).organize(coupon);
        }
        ReflectionTestUtils.setField(userRepository.findById(me.getId()).orElseThrow(), "aiAgreedAt", null);
        entityManager.flush();

        SearchResult browsed = searchService.search(me.getId(), "", coupon.getId());
        assertThat(browsed.items()).hasSize(50);
        assertThat(browsed.tooMany()).isTrue();
        assertThat(browsed.textExcluded()).isFalse();
        SearchResult searched = searchService.search(me.getId(), "숨은", coupon.getId());
        assertThat(searched.items()).isEmpty();
        assertThat(searched.textExcluded()).isTrue();
        results(me, "숨은", coupon.getId())
                .andExpect(content().string(containsString("찾는 <b>사진</b>이 없어요")));
        results(me, "", coupon.getId())
                .andExpect(content().string(not(containsString("찾는 <b>사진</b>이 없어요"))));
    }

    @Test
    void 화면은_로그인과_CSRF가_필요하고_검색어를_로그에_남기지_않는다(CapturedOutput output) throws Exception {
        screenshot(me, "extractedText", null, "로그에남으면안되는글자", null);
        mockMvc.perform(get("/search")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/search/results").with(user(me)).param("q", "쿠폰")).andExpect(status().isForbidden());
        mockMvc.perform(get("/search").with(user(me))).andExpect(status().isOk())
                .andExpect(content().string(containsString("<b>폴더, 제목, 메모</b>로 찾아요.")))
                .andExpect(content().string(containsString("사진 속 글자 검색은 <b>퍼키에게 맡겨 정리한 사진</b>만 돼요")))
                .andExpect(content().string(containsString("폴더, 제목, 메모로 검색")))
                .andExpect(content().string(containsString("class=\"top-fill\"")))
                .andExpect(content().string(containsString("class=\"tabbar\"")))
                .andExpect(content().string(containsString(">전체</span>")))
                .andExpect(content().string(containsString(">맛집·장소</span>")))
                .andExpect(content().string(not(containsString("찾는 <b>사진</b>이 없어요"))));
        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(containsString("href=\"/search\" aria-label=\"검색\"")));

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
                .andExpect(content().string(containsString("<a href=\"/\" aria-current=\"page\">")))
                .andExpect(content().string(not(containsString("aria-label=\"미정리로\""))));
        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("aria-label=\"미정리로\"")))
                .andExpect(content().string(not(containsString("data-back"))));
        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId()).param("from", "search").with(user(other)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/archive/screenshots/" + screenshot.getId() + "/delete").param("from", "search")
                        .param("back", "detail").with(user(me)))
                .andExpect(content().string(containsString(
                        "href=\"/archive/screenshots/" + screenshot.getId() + "?from=search\"")));
        mockMvc.perform(post("/archive/screenshots/" + screenshot.getId() + "/delete").param("from", "search")
                        .with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/search#return"));
    }

    private org.springframework.test.web.servlet.ResultActions results(LoginUser owner, String query, Long folder)
            throws Exception {
        entityManager.flush();
        var request = post("/search/results").with(user(owner)).with(csrf()).param("q", query);
        if (folder != null) {
            request.param("folder", folder.toString());
        }
        return mockMvc.perform(request);
    }

    private SearchResult search(LoginUser owner, String query) {
        return searchService.search(owner.getId(), query, null);
    }

    private List<Long> ids(LoginUser owner, String query) {
        entityManager.flush();
        return searchService.search(owner.getId(), query, null).items().stream().map(SearchItem::id).toList();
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
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
