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

import com.chakchak.domain.Category;
import com.chakchak.domain.DraftAction;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.domain.Tag;
import com.chakchak.dto.ApplyItem;
import com.chakchak.dto.ApplySummary;
import com.chakchak.dto.DraftRequest;
import com.chakchak.dto.Folder;
import com.chakchak.dto.ResultItem;
import com.chakchak.dto.SortItem;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ApplyService;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.CategoryRequiredException;
import com.chakchak.service.CategoryService;
import com.chakchak.service.ResultChangedException;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.SortService;
import com.chakchak.service.UserService;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.FileSystemUtils;

class ApplyAndArchiveTests extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired SortService sortService;
    @Autowired ApplyService applyService;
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
    void 정리_나중에_삭제를_적용하면_장수가_일치한다() throws Exception {
        Screenshot organize = upload(me);
        Screenshot later = upload(me);
        Screenshot delete = upload(me);
        Screenshot untouched = upload(me);
        Category category = category(me);
        draft(me, organize, category.getId(), "Sale,커피", "메모", DraftAction.ORGANIZE);
        draft(me, later, category.getId(), "보류", "나중에 볼 것", DraftAction.LATER);
        draft(me, delete, null, null, null, DraftAction.DELETE);
        Path deletedFile = uploadDir.resolve(delete.getFilePath());

        assertThat(sortService.result(me.getId(), false).items()).extracting(ResultItem::id)
                .containsExactly(organize.getId(), later.getId(), delete.getId());
        ApplySummary summary = applyService.apply(me.getId(), shown(me, false));
        flushAndClear();

        assertThat(summary).isEqualTo(new ApplySummary(1, 1, 1));
        assertThat(find(organize)).satisfies(saved -> {
            assertThat(saved.getStatus()).isEqualTo(ScreenshotStatus.ORGANIZED);
            assertThat(saved.getCategory().getId()).isEqualTo(category.getId());
            assertThat(saved.getMemo()).isEqualTo("메모");
            assertThat(saved.getTags()).extracting(Tag::getName).containsExactlyInAnyOrder("Sale", "커피");
        });
        assertThat(find(later)).satisfies(saved -> {
            assertThat(saved.isLater()).isTrue();
            assertThat(saved.getCategory()).isNull();
            assertThat(saved.getMemo()).isEqualTo("나중에 볼 것");
            assertThat(saved.getTags()).extracting(Tag::getName).containsExactly("보류");
        });
        assertThat(screenshotRepository.findById(delete.getId())).isEmpty();
        assertThat(deletedFile).doesNotExist();
        assertThat(uploadDir.resolve(organize.getFilePath())).exists();
        assertThat(find(untouched).getStatus()).isEqualTo(ScreenshotStatus.UNORGANIZED);
        assertThat(draftRepository.count()).isZero();

        // 홈의 장수와 보관함의 폴더 장수가 일치한다.
        assertThat(screenshotService.summarize(me.getId())).satisfies(home -> {
            assertThat(home.total()).isEqualTo(3);
            assertThat(home.organized()).isEqualTo(1);
            assertThat(home.unorganized()).isEqualTo(2);
        });
        var archive = archiveService.folders(me.getId());
        assertThat(archive.folders().stream().mapToLong(Folder::count).sum()).isEqualTo(1);
        assertThat(archive.laterCount()).isEqualTo(1);
    }

    @Test
    void 카테고리가_없는_정리_항목이_있으면_아무것도_적용하지_않는다() throws Exception {
        Screenshot ready = upload(me);
        Screenshot missing = upload(me);
        draft(me, ready, null, null, null, DraftAction.DELETE);
        draft(me, missing, null, "태그", null, DraftAction.ORGANIZE);

        assertThat(sortService.result(me.getId(), false).applicable()).isFalse();
        mockMvc.perform(get("/sort/result").with(user(me)))
                .andExpect(content().string(containsString("폴더를 골라 주세요.")))
                .andExpect(content().string(matchesPattern("(?s).*<button type=\"submit\" disabled=\"disabled\">.*")));
        assertThatThrownBy(() -> applyService.apply(me.getId(), shown(me, false)))
                .isInstanceOf(CategoryRequiredException.class);

        assertThat(screenshotRepository.findById(ready.getId())).isPresent();
        assertThat(uploadDir.resolve(ready.getFilePath())).exists();
        assertThat(draftRepository.count()).isEqualTo(2);
    }

    @Test
    void 결과를_본_뒤_바뀌었으면_적용하지_않는다() throws Exception {
        Screenshot first = upload(me);
        Screenshot second = upload(me);
        draft(me, first, null, null, null, DraftAction.DELETE);
        draft(me, second, null, null, null, DraftAction.DELETE);
        List<ApplyItem> shown = shown(me, false);

        // 다른 탭에서 삭제를 취소하고 메모를 남긴 경우
        draft(me, second, category(me).getId(), null, "남길 것", DraftAction.ORGANIZE);

        assertThatThrownBy(() -> applyService.apply(me.getId(), shown))
                .isInstanceOf(ResultChangedException.class);
        assertThat(screenshotRepository.count()).isEqualTo(2);
        assertThat(uploadDir.resolve(first.getFilePath())).exists();
        assertThat(uploadDir.resolve(second.getFilePath())).exists();
    }

    @Test
    void 같은_적용_요청은_한_번만_반영한다() throws Exception {
        Screenshot screenshot = upload(me);
        draft(me, screenshot, category(me).getId(), "a", null, DraftAction.ORGANIZE);
        String item = screenshot.getId() + "_" + shown(me, false).getFirst().draftVersion();

        mockMvc.perform(post("/sort/apply").param("item", item).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("message", "정리 1장, 나중에 0장, 삭제 0장을 적용했습니다."));
        mockMvc.perform(post("/sort/apply").param("item", item).with(user(me)).with(csrf()))
                .andExpect(redirectedUrl("/sort/result?later=false"))
                .andExpect(flash().attributeExists("error"));

        assertThat(tagRepository.count()).isEqualTo(1);
    }

    @Test
    void 남의_항목은_적용할_수_없고_CSRF가_필요하다() throws Exception {
        Screenshot theirs = upload(other);
        draft(other, theirs, null, null, null, DraftAction.DELETE);
        List<ApplyItem> theirItems = shown(other, false);

        assertThatThrownBy(() -> applyService.apply(me.getId(), theirItems))
                .isInstanceOf(ResultChangedException.class);
        mockMvc.perform(post("/sort/apply").param("item", "1_1").with(user(other)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/sort/apply").param("item", "wrong").with(user(other)).with(csrf()))
                .andExpect(status().isBadRequest());

        assertThat(screenshotRepository.findById(theirs.getId())).isPresent();
        assertThat(uploadDir.resolve(theirs.getFilePath())).exists();
    }

    @Test
    void 삭제가_실패해_롤백하면_파일을_남긴다() throws Exception {
        Screenshot screenshot = upload(me);
        draft(me, screenshot, null, null, null, DraftAction.DELETE);
        List<ApplyItem> items = shown(me, false);
        doThrow(new DataAccessResourceFailureException("삭제 실패"))
                .when(screenshotRepository).delete(any(Screenshot.class));

        assertThatThrownBy(() -> applyService.apply(me.getId(), items))
                .isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(uploadDir.resolve(screenshot.getFilePath())).exists();
    }

    @Test
    void 대소문자만_다른_태그는_하나를_함께_쓰고_사용자끼리는_나눈다() throws Exception {
        for (LoginUser owner : List.of(me, me, other)) {
            Screenshot screenshot = upload(owner);
            draft(owner, screenshot, category(owner).getId(),
                    sequence == 2 ? "SALE" : "sale", null, DraftAction.ORGANIZE);
            applyService.apply(owner.getId(), shown(owner, false));
        }

        assertThat(tagRepository.findAll()).extracting(Tag::getName).containsExactly("sale", "sale");
    }

    @Test
    void 다시_정리할_때_이전_태그와_메모를_채워_보여준다() throws Exception {
        Screenshot screenshot = upload(me);
        Category category = category(me);
        draft(me, screenshot, category.getId(), "쿠폰함", "중요", DraftAction.ORGANIZE);
        applyService.apply(me.getId(), shown(me, false));
        flushAndClear();
        categoryService.delete(me.getId(), category.getId());
        flushAndClear();

        assertThat(sortService.open(me.getId(), true).items()).singleElement().satisfies(item -> {
            assertThat(item.drafted()).isFalse();
            assertThat(item.tags()).isEqualTo("쿠폰함");
            assertThat(item.memo()).isEqualTo("중요");
        });
    }

    @Test
    void 결과의_수정은_해당_항목부터_보여준다() throws Exception {
        Screenshot first = upload(me);
        Screenshot second = upload(me);

        var session = sortService.open(me.getId(), false);

        assertThat(session.items()).extracting(SortItem::id).containsExactly(first.getId(), second.getId());
        assertThat(session.indexOf(second.getId())).isEqualTo(1);
        assertThat(session.indexOf(null)).isZero();
        mockMvc.perform(get("/sort").param("item", second.getId().toString()).with(user(me)))
                .andExpect(content().string(containsString("data-start=\"1\"")));
    }

    @Test
    void 보관함은_본인의_폴더와_상세를_보여준다() throws Exception {
        Screenshot screenshot = upload(me);
        Category category = category(me);
        draft(me, screenshot, category.getId(), "태그1", "<i>메모</i>", DraftAction.ORGANIZE);
        applyService.apply(me.getId(), shown(me, false));
        flushAndClear();

        mockMvc.perform(get("/archive").with(user(me)))
                .andExpect(content().string(containsString("<h2 class=\"section\">폴더</h2>")))
                .andExpect(content().string(containsString("<strong class=\"folder-name\">" + category.getName() + "</strong>")))
                .andExpect(content().string(containsString("<span class=\"folder-count\">1장</span>")))
                .andExpect(content().string(containsString("class=\"folder-icon\"")))
                .andExpect(content().string(not(containsString("/screenshots/" + screenshot.getId() + "/image"))))
                .andExpect(content().string(containsString("나중에 (0장)")));
        mockMvc.perform(get("/archive/categories/{id}", category.getId()).with(user(me)))
                .andExpect(content().string(containsString("/screenshots/" + screenshot.getId() + "/image")));
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("폴더: <strong class=\"detail-folder\">" + category.getName() + "</strong>")))
                .andExpect(content().string(containsString("<span class=\"tag\">#태그1</span>")))
                .andExpect(content().string(containsString("class=\"detail-photo\"")))
                .andExpect(content().string(containsString("class=\"detail-date\"")))
                .andExpect(content().string(containsString("class=\"btn btn-danger detail-delete\"")))
                .andExpect(content().string(containsString("&lt;i&gt;메모&lt;/i&gt;")));
        mockMvc.perform(get("/archive/screenshots/{id}/delete", screenshot.getId()).with(user(me)))
                .andExpect(content().string(containsString("사진의 원본은 남아 있어요")));

        for (String url : List.of("/archive/categories/" + category.getId(),
                "/archive/screenshots/" + screenshot.getId(),
                "/archive/screenshots/" + screenshot.getId() + "/delete")) {
            mockMvc.perform(get(url).with(user(other))).andExpect(status().isNotFound());
            mockMvc.perform(get(url)).andExpect(redirectedUrl("/login"));
        }
        mockMvc.perform(get("/archive/later").with(user(me))).andExpect(status().isOk());
    }

    @Test
    void 상세에서_삭제하면_정보와_파일을_지우고_태그는_남긴다() throws Exception {
        Screenshot screenshot = upload(me);
        Category category = category(me);
        draft(me, screenshot, category.getId(), "남는태그", null, DraftAction.ORGANIZE);
        applyService.apply(me.getId(), shown(me, false));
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
        draft(me, screenshot, null, null, "메모", DraftAction.ORGANIZE);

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

    private void draft(LoginUser owner, Screenshot screenshot, Long categoryId, String tags, String memo,
                       DraftAction action) {
        sortService.saveDraft(owner.getId(), screenshot.getId(), new DraftRequest(categoryId, tags, memo, action, null, null));
    }

    /** 결과 화면이 보내는 값 */
    private List<ApplyItem> shown(LoginUser owner, boolean later) {
        return sortService.result(owner.getId(), later).items().stream()
                .map(item -> new ApplyItem(item.id(), item.version()))
                .toList();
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
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
