package com.chakchak.controller;

import com.chakchak.dto.ScreenshotImage;
import com.chakchak.dto.UploadFile;
import com.chakchak.dto.UploadResponse;
import com.chakchak.dto.UploadResult;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ScreenshotService;
import com.chakchak.service.UploadService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/screenshots")
@RequiredArgsConstructor
public class ScreenshotController {

    /** upload.js의 BATCH_SIZE와 같다. */
    private static final int MAX_FILES_PER_REQUEST = 5;

    private final UploadService uploadService;
    private final ScreenshotService screenshotService;

    /**
     * @param lastModified 파일 순서대로 쉼표로 이은 수정 시각(ms). 요청 항목 수를 줄이려고 하나로 보낸다.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UploadResponse upload(@AuthenticationPrincipal LoginUser loginUser,
                                 @RequestParam("files") List<MultipartFile> files,
                                 @RequestParam(value = "lastModified", defaultValue = "") String lastModified) {
        if (files.isEmpty() || files.size() > MAX_FILES_PER_REQUEST) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "한 번에 1~" + MAX_FILES_PER_REQUEST + "장을 보낼 수 있습니다.");
        }
        String[] times = lastModified.split(",", -1);
        List<UploadFile> uploadFiles = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            MultipartFile file = files.get(i);
            uploadFiles.add(new UploadFile(file.getOriginalFilename(), file.getSize(), file,
                    i < times.length ? parseTime(times[i]) : null));
        }
        UploadResult result = uploadService.upload(loginUser.getId(), uploadFiles);
        return new UploadResponse(result, screenshotService.summarize(loginUser.getId()));
    }

    /** 사진은 바뀌지 않으므로 이 기기의 브라우저에만 하루 보관한다. */
    private static final CacheControl IMAGE_CACHE = CacheControl.maxAge(Duration.ofDays(1)).cachePrivate();

    @GetMapping("/{id}/image")
    public ResponseEntity<Resource> image(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id) {
        return cached(screenshotService.findImage(loginUser.getId(), id));
    }

    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<Resource> thumbnail(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id) {
        return cached(screenshotService.findThumbnail(loginUser.getId(), id));
    }

    private static ResponseEntity<Resource> cached(ScreenshotImage image) {
        return ResponseEntity.ok()
                .cacheControl(IMAGE_CACHE)
                .contentType(MediaType.parseMediaType(image.contentType()))
                .body(image.resource());
    }

    /** 참고값이므로 읽을 수 없으면 없는 것으로 본다. */
    private static Long parseTime(String value) {
        try {
            return Long.valueOf(value.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
