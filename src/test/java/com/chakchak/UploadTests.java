package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.util.FileSystemUtils;

class UploadTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired CategoryService categoryService;
    @Autowired DeleteService deleteService;
    @Autowired CategoryRepository categoryRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EntityManager entityManager;
    @Value("${app.upload-dir}") Path uploadDir;

    LoginUser me;
    LoginUser other;

    @BeforeEach
    void setUp() throws IOException {
        // 테스트 전용 폴더인지 확인한 뒤 비운다.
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
    void 허용한_형식을_미정리로_저장한다() throws Exception {
        upload(me, "", png("a.png", 1), jpeg("b.jpg", 2), webp("c.webp", 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.saved").value(3))
                .andExpect(jsonPath("$.result.failed").value(0))
                .andExpect(jsonPath("$.summary.total").value(3))
                .andExpect(jsonPath("$.summary.organized").value(0))
                .andExpect(jsonPath("$.summary.unorganized").value(3));

        assertThat(screenshots(me)).hasSize(3).allSatisfy(screenshot -> {
            assertThat(screenshot.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
            assertThat(screenshot.isLater()).isFalse();
            assertThat(screenshot.getCategory()).isNull();
            assertThat(screenshot.getExpiryStatus()).isEqualTo(ExpiryStatus.UNCONFIRMED);
            assertThat(screenshot.getFilePath()).matches("[0-9a-f-]{36}\\.(png|jpg|webp)");
            assertThat(uploadDir.resolve(screenshot.getFilePath())).exists();
        });
        assertThat(screenshots(me)).extracting(Screenshot::getContentType)
                .containsExactly("image/png", "image/jpeg", "image/webp");
    }

    @Test
    void 이름이_아니라_내용으로_형식을_판단한다() throws Exception {
        MockMultipartFile fakePng = file("fake.png", "<script>alert(1)</script>".getBytes());
        MockMultipartFile gif = file("a.gif", "GIF89a....".getBytes());
        MockMultipartFile empty = file("empty.jpg", new byte[0]);
        MockMultipartFile jpegNamedTxt = jpeg("real.txt", 1);

        upload(me, "", fakePng, gif, empty, jpegNamedTxt)
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.failed").value(3));

        assertThat(screenshots(me)).singleElement()
                .extracting(Screenshot::getContentType).isEqualTo("image/jpeg");
        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    void 열_메가바이트를_넘는_파일은_실패다() throws Exception {
        byte[] tooLarge = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(png("x", 1).getBytes(), 0, tooLarge, 0, 8);

        upload(me, "", file("large.png", tooLarge), png("small.png", 2))
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.failed").value(1));
    }

    @Test
    void 같은_사용자의_같은_파일은_중복이고_다른_사용자는_저장한다() throws Exception {
        upload(me, "", png("a.png", 1), png("same.png", 1))
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.duplicated").value(1));
        upload(me, "", png("again.png", 1)).andExpect(jsonPath("$.result.duplicated").value(1));
        upload(other, "", png("a.png", 1)).andExpect(jsonPath("$.result.saved").value(1));

        assertThat(screenshots(me)).hasSize(1);
        assertThat(storedFiles()).hasSize(2);
    }

    @Test
    void 중복인_파일의_이름을_알려준다() throws Exception {
        upload(me, "", png("first.png", 1))
                .andExpect(jsonPath("$.result.duplicates").isEmpty());

        upload(me, "", png("renamed.png", 1), png("new.png", 2), png("copy-of-new.png", 2))
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.duplicated").value(2))
                .andExpect(jsonPath("$.result.duplicates[0]").value("renamed.png"))
                .andExpect(jsonPath("$.result.duplicates[1]").value("copy-of-new.png"))
                .andExpect(jsonPath("$.result.failures").isEmpty());
    }

    @Test
    void 삭제한_사진을_다시_올리면_새_미정리_스크린샷으로_저장한다() throws Exception {
        MockMultipartFile file = png("again.png", 1);
        upload(me, "", file);
        Screenshot first = screenshots(me).getFirst();
        first.organize(myCategory());
        screenshotRepository.flush();
        deleteService.delete(me.getId(), first.getId());
        entityManager.flush();
        entityManager.clear();

        upload(me, "", file)
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.duplicated").value(0))
                .andExpect(jsonPath("$.summary.total").value(1))
                .andExpect(jsonPath("$.summary.organized").value(0));

        assertThat(screenshots(me)).singleElement().satisfies(second -> {
            assertThat(second.getId()).isNotEqualTo(first.getId());
            assertThat(second.getFilePath()).isNotEqualTo(first.getFilePath());
            assertThat(second.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
            assertThat(second.getCategory()).isNull();
            assertThat(uploadDir.resolve(second.getFilePath())).exists();
        });
        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    void 촬영일은_수정_시각을_쓰고_이상하면_업로드일을_쓴다() throws Exception {
        // 한국 시간 5월 2일 00:30은 UTC로는 5월 1일이다.
        long valid = ZonedDateTime.of(2026, 5, 2, 0, 30, 0, 0, Screenshot.ZONE).toInstant().toEpochMilli();
        long future = System.currentTimeMillis() + 86_400_000L;
        long tooOld = ZonedDateTime.of(1999, 12, 31, 12, 0, 0, 0, Screenshot.ZONE).toInstant().toEpochMilli();

        upload(me, valid + "," + future + "," + tooOld + ",abc",
                png("1", 1), png("2", 2), png("3", 3), png("4", 4));
        upload(me, "", png("5", 5));

        LocalDate today = LocalDate.now(Screenshot.ZONE);
        assertThat(screenshots(me)).extracting(Screenshot::getTakenOn)
                .containsExactly(LocalDate.of(2026, 5, 2), today, today, today, today);
    }

    /** 브라우저가 시간 정보 대신 현재 시각을 넣는 경우. 기기 시계가 서버보다 빠를 수도 있다. */
    @Test
    void 수정_시각이_현재이거나_조금_앞서도_저장하고_업로드일이_된다() throws Exception {
        LocalDate before = LocalDate.now(Screenshot.ZONE);
        long now = System.currentTimeMillis();

        upload(me, now + "," + (now + 60_000), png("now.png", 1), png("ahead.png", 2))
                .andExpect(jsonPath("$.result.saved").value(2))
                .andExpect(jsonPath("$.result.failed").value(0));

        assertThat(screenshots(me)).extracting(Screenshot::getTakenOn)
                .allSatisfy(takenOn -> assertThat(takenOn).isBetween(before, LocalDate.now(Screenshot.ZONE)));
        assertThat(storedFiles()).hasSize(2);
    }

    @Test
    void 한_번에_다섯_장까지만_받는다() throws Exception {
        upload(me, "", png("1", 1), png("2", 2), png("3", 3), png("4", 4), png("5", 5), png("6", 6))
                .andExpect(status().isBadRequest());

        assertThat(screenshots(me)).isEmpty();
    }

    @Test
    void 사용자당_500장까지_저장한다() throws Exception {
        for (int i = 0; i < 499; i++) {
            jdbcTemplate.update("""
                    insert into screenshot (user_id, file_path, content_type, file_hash, status, later,
                        taken_on, uploaded_at, expiry_status, retry_count, version)
                    values (?, ?, 'image/png', ?, 'UNORGANIZED', false, current_date, now(6), 'UNCONFIRMED', 0, 0)
                    """, me.getId(), "seed-" + i, "seed-" + i);
        }

        upload(me, "", png("500", 1), png("501", 2))
                .andExpect(jsonPath("$.result.saved").value(1))
                .andExpect(jsonPath("$.result.failed").value(1))
                .andExpect(jsonPath("$.summary.total").value(500));
        // 이미 올린 파일은 한도가 차도 중복으로 알린다.
        upload(me, "", png("500", 1)).andExpect(jsonPath("$.result.duplicated").value(1));

        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    void DB_저장에_실패하면_파일을_남기지_않는다() throws Exception {
        doThrow(new DataAccessResourceFailureException("저장 실패"))
                .when(screenshotRepository).saveAndFlush(any());

        upload(me, "", png("a.png", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.failed").value(1));

        assertThat(storedFiles()).isEmpty();
    }

    @Test
    void 로그인과_CSRF_토큰이_필요하다() throws Exception {
        mockMvc.perform(multipart("/screenshots").file(png("a", 1)).with(user(me)))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart("/screenshots").file(png("a", 1)).with(csrf()))
                .andExpect(redirectedUrl("/login"));

        assertThat(storedFiles()).isEmpty();
    }

    @Test
    void 이미지는_본인만_볼_수_있다() throws Exception {
        MockMultipartFile file = png("a.png", 1);
        upload(me, "", file);
        Long id = screenshots(me).getFirst().getId();

        mockMvc.perform(get("/screenshots/{id}/image", id).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(file.getBytes()))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mockMvc.perform(get("/screenshots/{id}/image", id).with(user(other))).andExpect(status().isNotFound());
        mockMvc.perform(get("/screenshots/{id}/image", id)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 홈은_본인의_장수를_보여준다() throws Exception {
        upload(me, "", png("1", 1), png("2", 2), png("3", 3));
        upload(other, "", png("4", 4));
        screenshots(me).get(0).organize(myCategory());
        screenshots(me).get(1).moveToLater();

        mockMvc.perform(get("/").with(user(me)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<span id=\"unorganized-count\">2</span>")));
        // 정리한 수와 올린 총 장수는 보관함에서 보여준다.
        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<strong id=\"organized-count\">1</strong>")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<span id=\"total-count\">3</span>")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<span id=\"unsorted-count\">2</span>")));
    }

    @Test
    void 카테고리를_지우면_스크린샷은_나중에로_옮기고_만료일은_남긴다() throws Exception {
        upload(me, "", png("1", 1));
        Screenshot screenshot = screenshots(me).getFirst();
        Category category = myCategory();
        screenshot.organize(category);
        screenshotRepository.flush();
        jdbcTemplate.update("update screenshot set expiry_status = 'CONFIRMED', expiry_date = '2026-12-31' where id = ?",
                screenshot.getId());
        // SQL로 바꾼 값을 다시 읽도록 영속성 컨텍스트를 비운다.
        entityManager.clear();

        categoryService.delete(me.getId(), category.getId());
        categoryRepository.flush();

        assertThat(jdbcTemplate.queryForMap("select * from screenshot where id = ?", screenshot.getId()))
                .containsEntry("status", "UNORGANIZED")
                .containsEntry("later", true)
                .containsEntry("category_id", null)
                .containsEntry("expiry_status", "CONFIRMED")
                .containsEntry("expiry_date", java.sql.Date.valueOf("2026-12-31"));
        assertThat(categoryRepository.findById(category.getId())).isEmpty();
    }

    @Test
    void 남의_카테고리로는_정리할_수_없다() throws Exception {
        upload(other, "", png("1", 1));
        Screenshot theirs = screenshots(other).getFirst();
        Category mine = myCategory();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> theirs.organize(mine))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(theirs.getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
    }

    private ResultActions upload(LoginUser loginUser, String lastModified, MockMultipartFile... files)
            throws Exception {
        var request = multipart("/screenshots");
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        return mockMvc.perform(request.param("lastModified", lastModified).with(user(loginUser)).with(csrf()));
    }

    private MockMultipartFile png(String name, int seed) {
        return file(name, new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', (byte) seed});
    }

    private MockMultipartFile jpeg(String name, int seed) {
        return file(name, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) seed});
    }

    private MockMultipartFile webp(String name, int seed) {
        return file(name, new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', 'L', (byte) seed});
    }

    private MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("files", name, "image/png", content);
    }

    private Category myCategory() {
        return categoryRepository.findAllByUserIdOrderById(me.getId()).getFirst();
    }

    private List<Screenshot> screenshots(LoginUser loginUser) {
        return screenshotRepository.findAll().stream()
                .filter(screenshot -> screenshot.getUser().getId().equals(loginUser.getId()))
                .sorted(java.util.Comparator.comparing(Screenshot::getId))
                .toList();
    }

    private List<Path> storedFiles() throws IOException {
        if (!Files.exists(uploadDir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(uploadDir)) {
            // 썸네일 폴더는 세지 않는다. (ThumbnailTests)
            return paths.filter(Files::isRegularFile).toList();
        }
    }

    private LoginUser signUp(String email) {
        userService.signUp("sub-" + email, email);
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
