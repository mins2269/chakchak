package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.Draft;
import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.dto.Folder;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.CategoryService;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.FileSystemUtils;

class ApplyAndArchiveTests extends IntegrationTest {

    @Autowired com.chakchak.repository.UserRepository userRepository;
    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired ArchiveService archiveService;
    @Autowired ScreenshotService screenshotService;
    @Autowired CategoryService categoryService;
    @Autowired CategoryRepository categoryRepository;
    @Autowired DraftRepository draftRepository;
    @Autowired TagRepository tagRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EntityManager entityManager;
    @Value("${app.upload-dir}") Path uploadDir;

    LoginUser me;
    LoginUser other;
    int sequence;

    @BeforeEach
    void setUp() throws IOException {
        assertThat(uploadDir).isEqualTo(Path.of("build/test-uploads"));
        FileSystemUtils.deleteRecursively(uploadDir);
        me = signUp("me@example.com");
        other = signUp("other@example.com");
    }

    @AfterEach
    void cleanUp() throws IOException {
        FileSystemUtils.deleteRecursively(uploadDir);
    }

    @Test
    void 보관함은_본인의_폴더와_상세를_보여준다() throws Exception {
        Screenshot screenshot = upload(me);
        Category category = category(me);
        organize(me, screenshot, category, "태그1", "<i>메모</i>");
        flushAndClear();

        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(containsString("<strong class=\"folder-name\">" + category.getName() + "</strong>")))
                .andExpect(content().string(containsString("<span class=\"folder-count\">1장</span>")))
                .andExpect(content().string(containsString("class=\"folder-svg\"")))
                .andExpect(content().string(not(containsString("/screenshots/" + screenshot.getId() + "/"))))
                .andExpect(content().string(containsString("<span id=\"unsorted-count\">0</span>")));
        mockMvc.perform(get("/archive/categories/{id}", category.getId()).with(user(me)))
                .andExpect(content().string(containsString("/screenshots/" + screenshot.getId() + "/thumbnail")));
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("<strong class=\"detail-folder\">" + category.getName() + "</strong>")))
                .andExpect(content().string(not(containsString("태그1"))))
                .andExpect(content().string(containsString("class=\"detail-photo\"")))
                .andExpect(content().string(containsString("class=\"detail-date\"")))
                .andExpect(content().string(containsString("class=\"btn-text text-danger detail-delete\"")))
                .andExpect(content().string(containsString("&lt;i&gt;메모&lt;/i&gt;")));
        mockMvc.perform(get("/archive/screenshots/{id}/delete", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("사진의 <b>원본은 남아</b> 있어요")));

        for (String url : List.of("/archive/categories/" + category.getId(),
                "/archive/screenshots/" + screenshot.getId(),
                "/archive/screenshots/" + screenshot.getId() + "/delete")) {
            mockMvc.perform(get(url).with(user(other))).andExpect(status().isNotFound());
            mockMvc.perform(get(url)).andExpect(redirectedUrl("/login"));
        }
        mockMvc.perform(get("/archive/unsorted").with(user(me))).andExpect(status().isOk());
    }

    @Test
    void 상세에서_삭제하면_정보와_파일을_지우고_태그는_남긴다() throws Exception {
        Screenshot screenshot = upload(me);
        Category category = category(me);
        organize(me, screenshot, category, "남는태그", null);
        flushAndClear();
        String url = "/archive/screenshots/" + screenshot.getId() + "/delete";

        mockMvc.perform(post(url).with(user(other)).with(csrf())).andExpect(status().isNotFound());
        mockMvc.perform(post(url).with(user(me))).andExpect(status().isForbidden());
        mockMvc.perform(post(url).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/archive/categories/" + category.getId()))
                .andExpect(flash().attribute("message", containsString("사진의 원본은 남아 있어요")));
        flushAndClear();

        assertThat(screenshotRepository.count()).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from screenshot_tag", Integer.class)).isZero();
        assertThat(tagRepository.count()).isEqualTo(1);
        assertThat(uploadDir.resolve(screenshot.getFilePath())).doesNotExist();
    }

    @Test
    void 임시_저장이_있는_스크린샷도_삭제할_수_있다() throws Exception {
        Screenshot screenshot = upload(me);
        Draft draft = Draft.of(screenshot);
        draft.edit(null, null, "메모", DraftAction.ORGANIZE, ExpirySelection.NOT_CHOSEN, Instant.now());
        draftRepository.saveAndFlush(draft);

        mockMvc.perform(post("/archive/screenshots/{id}/delete", screenshot.getId()).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/archive/unsorted"));
        flushAndClear();

        assertThat(screenshotRepository.count()).isZero();
        assertThat(draftRepository.count()).isZero();
    }

    private Screenshot upload(LoginUser owner) throws Exception {
        int number = ++sequence;
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', (byte) number};
        mockMvc.perform(multipart("/screenshots")
                        .file(new MockMultipartFile("files", number + ".png", "image/png", png))
                        .with(user(owner)).with(csrf()))
                .andExpect(status().isOk());
        return screenshotRepository.findAll().stream()
                .max(Comparator.comparing(Screenshot::getId))
                .orElseThrow();
    }

    private void organize(LoginUser owner, Screenshot screenshot, Category category, String tag, String memo) {
        Screenshot saved = screenshotRepository.findById(screenshot.getId()).orElseThrow();
        Tag saving = tagRepository.save(Tag.create(userRepository.findById(owner.getId()).orElseThrow(), tag));
        saved.organize(category);
        saved.describe(memo, List.of(saving));
    }

    private Screenshot find(Screenshot screenshot) {
        return screenshotRepository.findById(screenshot.getId()).orElseThrow();
    }

    private Category category(LoginUser owner) {
        return categoryRepository.findAllByUserIdOrderById(owner.getId()).getFirst();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
