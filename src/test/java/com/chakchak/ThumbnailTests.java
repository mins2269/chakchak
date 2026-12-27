package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chakchak.domain.Screenshot;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.service.AccountDeletionService;
import com.chakchak.service.DeleteService;
import com.chakchak.security.LoginUser;
import com.chakchak.service.UserService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

class ThumbnailTests extends IntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserService userService;
    @Autowired
    DeleteService deleteService;
    @Autowired
    AccountDeletionService accountDeletionService;
    @Autowired
    ScreenshotRepository repository;
    @Value("${app.upload-dir}")
    Path uploadDir;

    LoginUser me;
    LoginUser other;

    @BeforeEach
    void setUp() {
        me = signUp("thumbnail@test.com");
        other = signUp("thumbnail-other@test.com");
    }

    @Test
    void 올리면_썸네일을_만들고_본인만_하루_캐시로_받는다() throws Exception {
        Screenshot screenshot = upload(png(900));

        assertThat(thumbnail(screenshot)).exists();
        mockMvc.perform(get("/screenshots/{id}/thumbnail", screenshot.getId()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("Cache-Control", "max-age=86400, private"));
        mockMvc.perform(get("/screenshots/{id}/image", screenshot.getId()).with(user(me)))
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control", "max-age=86400, private"));
        mockMvc.perform(get("/screenshots/{id}/thumbnail", screenshot.getId()).with(user(other)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/screenshots/{id}/thumbnail", screenshot.getId()))
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void 만들_수_없으면_원본을_보여준다() throws Exception {
        byte[] broken = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 7};
        Screenshot screenshot = upload(broken);

        mockMvc.perform(get("/screenshots/{id}/thumbnail", screenshot.getId()).with(user(me)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(broken));
    }

    @Test
    void 홈은_썸네일을_상세는_원본을_쓴다() throws Exception {
        Screenshot screenshot = upload(png(901));
        String base = "/screenshots/" + screenshot.getId();

        mockMvc.perform(get("/").with(user(me))).andExpect(content().string(containsString(base + "/thumbnail")));
        mockMvc.perform(get("/archive/screenshots/{id}", screenshot.getId()).with(user(me)))
                // 작은 사진은 썸네일이고, 원본은 뷰어를 여는 링크에만 있다.
                .andExpect(content().string(containsString("class=\"detail-photo\" src=\"" + base + "/thumbnail\"")))
                .andExpect(content().string(containsString("class=\"detail-zoom\" href=\"" + base + "/image\"")))
                .andExpect(content().string(not(containsString("src=\"" + base + "/image\""))));
    }

    @Test
    void 사진을_삭제하면_썸네일도_지운다() throws Exception {
        Screenshot screenshot = upload(png(902));

        deleteService.delete(me.getId(), screenshot.getId());

        assertThat(uploadDir.resolve(screenshot.getFilePath())).doesNotExist();
        assertThat(thumbnail(screenshot)).doesNotExist();
    }

    @Test
    void 회원_탈퇴하면_본인의_썸네일만_지운다() throws Exception {
        Screenshot mine = upload(png(903));
        LoginUser first = me;
        me = other;
        Screenshot theirs = upload(png(904));

        accountDeletionService.delete(first.getId(), "password1");

        assertThat(thumbnail(mine)).doesNotExist();
        assertThat(uploadDir.resolve(mine.getFilePath())).doesNotExist();
        assertThat(thumbnail(theirs)).exists();
    }

    private Path thumbnail(Screenshot screenshot) {
        return uploadDir.resolve("thumbs").resolve(screenshot.getFilePath() + ".jpg");
    }

    private Screenshot upload(byte[] content) throws Exception {
        mockMvc.perform(multipart("/screenshots")
                        .file(new MockMultipartFile("files", "a.png", "image/png", content))
                        .with(user(me)).with(csrf()))
                .andExpect(status().isOk());
        return repository.findAll().stream()
                .filter(screenshot -> screenshot.getUser().getId().equals(me.getId()))
                .reduce((first, second) -> second).orElseThrow();
    }

    private static byte[] png(int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(600, height, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }

    private LoginUser signUp(String email) {
        userService.signUp(email, "password1");
        return (LoginUser) userDetailsService.loadUserByUsername(email);
    }
}
