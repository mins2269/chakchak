package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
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
import org.springframework.test.web.servlet.ResultActions;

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
    void 비밀번호가_맞으면_본인의_파일과_모든_데이터를_지우고_로그인_화면으로_보낸다() throws Exception {
        List<Path> mine = fill(me);
        List<Path> theirs = fill(other);
        assertThat(counts(me)).allSatisfy(count -> assertThat(count).isPositive());
        List<Integer> others = counts(other);
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(post("/settings/withdraw").with(user(me)).with(csrf()).session(session)
                        .param("password", "password1"))
                .andExpect(redirectedUrl("/login?withdrawn"));

        assertThat(counts(me)).allSatisfy(count -> assertThat(count).isZero());
        assertThat(mine).allSatisfy(path -> assertThat(path).doesNotExist());
        assertThat(counts(other)).isEqualTo(others);
        assertThat(theirs).allSatisfy(path -> assertThat(path).exists());
        assertThat(session.isInvalid()).isTrue();
        mockMvc.perform(get("/login").param("withdrawn", "")).andExpect(content().string(containsString("탈퇴했어요")));
    }

    @Test
    void 다른_기기에_남은_세션은_다음_요청에서_로그아웃한다() throws Exception {
        withdraw("password1").andExpect(redirectedUrl("/login?withdrawn"));

        mockMvc.perform(get("/").with(user(me))).andExpect(redirectedUrl("/login?withdrawn"));
        mockMvc.perform(get("/").with(user(other))).andExpect(status().isOk());
    }

    @Test
    void 탈퇴한_이메일은_로그인할_수_없고_다시_가입할_수_있다() throws Exception {
        Cookie remember = mockMvc.perform(post("/login").with(csrf()).param("email", "leaver@example.com")
                        .param("password", "password1").param("remember-me", "on"))
                .andReturn().getResponse().getCookie("remember-me");
        withdraw("password1");

        mockMvc.perform(get("/archive").cookie(remember)).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/login").with(csrf()).param("email", "leaver@example.com").param("password", "password1"))
                .andExpect(redirectedUrl("/login?error"));
        userService.signUp("leaver@example.com", "password1");
        assertThat(userRepository.findByEmail("leaver@example.com").orElseThrow().getId()).isNotEqualTo(me.getId());
    }

    @Test
    void 비밀번호가_틀리면_지우지_않고_5번_틀리면_잠시_막는다() throws Exception {
        List<Path> mine = fill(me);
        List<Integer> before = counts(me);
        for (String wrong : new String[] {"", "password2", "x".repeat(200), "틀림", "nope1234"}) {
            withdraw(wrong).andExpect(status().isOk())
                    .andExpect(content().string(containsString("비밀번호가 맞지 않아요")));
        }

        withdraw("password1").andExpect(content().string(containsString("잠시 막았어요")));

        assertThat(counts(me)).isEqualTo(before);
        assertThat(mine).allSatisfy(path -> assertThat(path).exists());
    }

    @Test
    void 탈퇴는_로그인과_CSRF_토큰이_필요하다() throws Exception {
        mockMvc.perform(get("/settings/withdraw")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(post("/settings/withdraw").with(user(me)).param("password", "password1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/settings/withdraw").with(user(me)))
                .andExpect(content().string(containsString("되돌릴 수 없어요")));
        mockMvc.perform(get("/settings").with(user(me)))
                .andExpect(content().string(containsString("action=\"/settings/withdraw\"")));
        // 비밀번호 칸은 두 화면 모두 로그인 화면과 같은 모양이다.
        for (String url : List.of("/settings", "/settings/withdraw")) {
            mockMvc.perform(get(url).with(user(me)))
                    .andExpect(content().string(matchesPattern(
                            "(?s).*<label class=\"auth-field\">[^<]*<input type=\"password\" name=\"password\"[^>]*placeholder=\"비밀번호 입력\".*")));
        }
        assertThat(userRepository.findById(me.getId())).isPresent();
    }

    private ResultActions withdraw(String password) throws Exception {
        return mockMvc.perform(post("/settings/withdraw").with(user(me)).with(csrf()).param("password", password));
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
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
