package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Draft;
import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.NotificationLog;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.Tag;
import com.chakchak.domain.User;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.NotificationLogRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.GoogleSession;
import com.chakchak.security.LoginUser;
import com.chakchak.service.PushService;
import com.chakchak.service.UserService;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 회원 탈퇴 */
class AccountDeletionTests extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final String SHOTS = "(select id from screenshot where user_id = ?)";

    @Autowired com.chakchak.repository.DraftRepository draftRepository;
    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired PushService pushService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired TagRepository tagRepository;
    @Autowired AnalysisResultRepository resultRepository;
    @Autowired NotificationLogRepository logRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Value("${app.upload-dir}") Path uploads;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() {
        me = signUp("leaver@example.com");
        other = signUp("stayer@example.com");
    }

    @Test
    void 구글_계정을_다시_확인하면_본인의_파일과_모든_데이터를_지우고_로그인_화면으로_보낸다() throws Exception {
        List<Path> mine = fill(me);
        List<Path> theirs = fill(other);
        assertThat(counts(me)).allSatisfy(count -> assertThat(count).isPositive());
        List<Integer> others = counts(other);
        MockHttpSession session = signedIn(me);

        // 확인하기 전에는 지우지 않는다.
        mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session))
                .andExpect(redirectedUrl("/settings/withdraw"));
        assertThat(counts(me)).allSatisfy(count -> assertThat(count).isPositive());

        confirm(session, sub(me.getUsername()), me.getUsername())
                .andExpect("/settings/withdraw");
        // 돌아온 것만으로는 지우지 않고, 한 번 더 눌러야 한다.
        assertThat(userRepository.findById(me.getId())).isPresent();
        mockMvc.perform(get("/settings/withdraw").session(session))
                .andExpect(content().string(containsString("Google 계정을 확인했어요")));
        mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session))
                .andExpect(redirectedUrl("/login?withdrawn"));

        assertThat(counts(me)).allSatisfy(count -> assertThat(count).isZero());
        assertThat(mine).allSatisfy(path -> assertThat(path).doesNotExist());
        assertThat(counts(other)).isEqualTo(others);
        assertThat(theirs).allSatisfy(path -> assertThat(path).exists());
        assertThat(session.isInvalid()).isTrue();
        mockMvc.perform(get("/login").param("withdrawn", "")).andExpect(content().string(containsString("탈퇴했어요")));
    }

    @Test
    void 다른_구글_계정이면_아무것도_지우지_않고_로그인도_그대로다() throws Exception {
        List<Path> mine = fill(me);
        List<Integer> before = counts(me);
        MockHttpSession session = signedIn(me);

        // 다른 가입자의 구글 계정과 가입하지 않은 구글 계정
        for (String someone : List.of(sub(other.getUsername()), "stranger-sub")) {
            confirm(session, someone, "someone@example.com").andExpect("/settings/withdraw?mismatch");
            mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session))
                    .andExpect(redirectedUrl("/settings/withdraw"));
        }

        assertThat(counts(me)).isEqualTo(before);
        assertThat(mine).allSatisfy(path -> assertThat(path).exists());
        mockMvc.perform(get("/archive").session(session)).andExpect(authenticated().withUsername(me.getUsername()));
    }

    @Test
    void 확인은_5분_동안_그_계정에서_한_번만_쓴다() throws Exception {
        MockHttpSession session = signedIn(me);
        for (GoogleSession.WithdrawProof proof : List.of(
                new GoogleSession.WithdrawProof(me.getId(), Instant.now().minus(GoogleSession.PROOF_VALIDITY)),
                new GoogleSession.WithdrawProof(other.getId(), Instant.now()))) {
            GoogleSession.prove(session, proof);
            mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session))
                    .andExpect(redirectedUrl("/settings/withdraw"));
        }
        assertThat(userRepository.findById(me.getId())).isPresent();
    }

    @Test
    void 구글에서_취소하면_지우지_않고_알려_준다() throws Exception {
        MockHttpSession session = signedIn(me);
        mockMvc.perform(post("/settings/withdraw/google").with(csrf()).session(session))
                .andExpect(redirectedUrl("/oauth2/authorization/google"));
        String state = authorizationQuery(session).get("state");

        mockMvc.perform(get("/login/oauth2/code/google").session(session)
                        .param("error", "access_denied").param("state", state))
                .andExpect(redirectedUrl("/settings/withdraw?failed"));

        assertThat(userRepository.findById(me.getId())).isPresent();
    }

    @Test
    void 다른_기기에_남은_세션은_다음_요청에서_로그아웃한다() throws Exception {
        withdraw(me);

        mockMvc.perform(get("/").with(user(me))).andExpect(redirectedUrl("/login?withdrawn"));
        mockMvc.perform(get("/").with(user(other))).andExpect(status().isOk());
    }

    @Test
    void 탈퇴하면_자동_로그인이_끝나고_같은_구글_계정으로_다시_가입한다() throws Exception {
        Cookie remember = googleSignIn(me.getUsername(), true, new MockHttpSession())
                .getResponse().getCookie("remember-me");
        withdraw(me);

        mockMvc.perform(get("/archive").cookie(remember)).andExpect(redirectedUrl("/login"));
        MvcResult joined = googleSignUp(me.getUsername(), false);
        assertThat(joined.getResponse().getRedirectedUrl()).isEqualTo("/welcome");
        assertThat(userRepository.findByEmail(me.getUsername()).orElseThrow().getId()).isNotEqualTo(me.getId());
    }

    @Test
    void 탈퇴는_로그인과_CSRF_토큰이_필요하다() throws Exception {
        mockMvc.perform(get("/settings/withdraw")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/settings/withdraw").with(user(me))).andExpect(status().isForbidden());
        mockMvc.perform(post("/settings/withdraw/google").with(user(me))).andExpect(status().isForbidden());
        mockMvc.perform(get("/settings/withdraw").with(user(me)))
                .andExpect(content().string(containsString("되돌릴 수 없어요")))
                .andExpect(content().string(containsString("Google로 확인하기")));
        mockMvc.perform(get("/settings").with(user(me)))
                .andExpect(content().string(containsString("action=\"/settings/withdraw/google\"")))
                .andExpect(content().string(not(containsString("type=\"password\""))));
    }

    private void withdraw(LoginUser owner) throws Exception {
        MockHttpSession session = signedIn(owner);
        confirm(session, sub(owner.getUsername()), owner.getUsername());
        mockMvc.perform(post("/settings/withdraw").with(csrf()).session(session))
                .andExpect(redirectedUrl("/login?withdrawn"));
    }

    private MockHttpSession signedIn(LoginUser owner) throws Exception {
        return (MockHttpSession) googleSignIn(owner.getUsername(), false, new MockHttpSession())
                .getRequest().getSession(false);
    }

    /** 탈퇴 확인을 위해 구글에 다녀온다. 돌려주는 것은 이동한 주소를 확인하는 도구다. */
    private Confirmed confirm(MockHttpSession session, String googleSub, String email) throws Exception {
        mockMvc.perform(post("/settings/withdraw/google").with(csrf()).session(session));
        String url = returnFromGoogle(googleSub, email, session).getResponse().getRedirectedUrl();
        return expected -> assertThat(url).isEqualTo(expected);
    }

    private interface Confirmed {
        void andExpect(String url);
    }

    /** 정리한 항목과 미정리 항목, 태그, 임시 저장, 분석 결과, 발송 기록, 알림 기기, 자동 로그인 토큰을 만든다. */
    private List<Path> fill(LoginUser owner) throws IOException {
        User found = userRepository.findById(owner.getId()).orElseThrow();
        Category category = categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
        Tag tag = tagRepository.save(Tag.create(found, "태그"));
        List<Path> paths = new ArrayList<>();

        Screenshot organized = screenshot(found, paths);
        organized.recordExtractedText("카페 할인 쿠폰 유효기간");
        resultRepository.saveAndFlush(AnalysisResult.suggested(organized, category, "교환권",
                LocalDate.of(2099, 1, 1), "유효기간", BASE));
        organized.organize(category);
        organized.describe("메모", List.of(tag));
        organized.confirmExpiry(LocalDate.of(2099, 1, 1));
        logRepository.save(NotificationLog.start(organized, BASE));

        Screenshot drafted = screenshot(found, paths);
        Draft draft = Draft.of(drafted);
        draft.edit(category, "제목", "메모", DraftAction.ORGANIZE, ExpirySelection.NOT_CHOSEN, BASE);
        draftRepository.save(draft);

        pushService.subscribe(owner.getId(), "https://web.push.apple.com/" + owner.getId(),
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]),
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]));
        jdbcTemplate.update("insert into persistent_logins (username, series, token, last_used) values (?, ?, 't', now())",
                owner.getUsername(), "series-" + owner.getId());
        screenshotRepository.flush();
        return paths;
    }

    private Screenshot screenshot(User owner, List<Path> paths) throws IOException {
        String name = "leave-" + owner.getId() + "-" + (++sequence) + ".png";
        Files.createDirectories(uploads);
        paths.add(Files.write(uploads.resolve(name), new byte[] {1}));
        return screenshotRepository.saveAndFlush(Screenshot.upload(owner, name, "image/png", name, null, BASE));
    }

    private List<Integer> counts(LoginUser owner) {
        screenshotRepository.flush();
        return List.of(
                count("users where id = ?", owner.getId()),
                count("screenshot where user_id = ?", owner.getId()),
                count("category where user_id = ?", owner.getId()),
                count("tag where user_id = ?", owner.getId()),
                count("push_subscription where user_id = ?", owner.getId()),
                count("persistent_logins where username = ?", owner.getUsername()),
                count("screenshot_tag where tag_id in (select id from tag where user_id = ?)", owner.getId()),
                count("draft where screenshot_id in " + SHOTS, owner.getId()),
                count("analysis_result where screenshot_id in " + SHOTS, owner.getId()),
                count("notification_log where screenshot_id in " + SHOTS, owner.getId()));
    }

    private int count(String from, Object argument) {
        return jdbcTemplate.queryForObject("select count(*) from " + from, Integer.class, argument);
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
