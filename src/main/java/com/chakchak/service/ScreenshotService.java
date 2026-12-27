package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.ScreenshotImage;
import com.chakchak.dto.ScreenshotSummary;
import com.chakchak.repository.ScreenshotRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScreenshotService {


    private final ScreenshotRepository screenshotRepository;
    private final FileStorage fileStorage;

    public ScreenshotSummary summarize(Long userId) {
        return new ScreenshotSummary(
                screenshotRepository.countByUserId(userId),
                screenshotRepository.countByUserIdAndStatus(userId, ScreenshotStatus.ORGANIZED),
                findUnorganized(userId, false).size(),
                screenshotRepository.countByUserIdAndLaterTrue(userId));
    }

    /**
     * '미정리'의 정의: 정리 완료가 아닌 항목. 예전의 '나중에' 항목도 포함한다. 홈의 장수, 직접 정리의 대상, 요약이
     * 모두 이 조회를 쓴다. 분석 중과 검토 대기도 포함한다. 오래 전에 올린 것부터.
     *
     * @param laterOnly true면 '나중에' 표시가 있는 것만 (예전 주소에서 쓴다)
     */
    public List<Screenshot> findUnorganized(Long userId, boolean laterOnly) {
        return laterOnly
                ? screenshotRepository.findAllByUserIdAndLaterAndStatusNotOrderByUploadedAtAscIdAsc(
                        userId, true, ScreenshotStatus.ORGANIZED)
                : screenshotRepository.findAllByUserIdAndStatusNotOrderByUploadedAtAscIdAsc(
                        userId, ScreenshotStatus.ORGANIZED);
    }

    /** 썸네일을 만들 수 없으면 원본을 준다. 만드는 동안 DB 연결을 잡지 않는다. */
    @Transactional(propagation = Propagation.SUPPORTS)
    public ScreenshotImage findThumbnail(Long userId, Long screenshotId) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        return fileStorage.thumbnail(screenshot.getFilePath())
                .map(thumbnail -> new ScreenshotImage(thumbnail, "image/jpeg"))
                .orElseGet(() -> findImage(userId, screenshotId));
    }

    public ScreenshotImage findImage(Long userId, Long screenshotId) {
        Screenshot screenshot = screenshotRepository.findByIdAndUserId(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        Resource resource = fileStorage.load(screenshot.getFilePath());
        if (!resource.exists()) {
            throw new ScreenshotNotFoundException();
        }
        return new ScreenshotImage(resource, screenshot.getContentType());
    }
}
