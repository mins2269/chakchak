package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.NotificationLogRepository;
import com.chakchak.repository.ScreenshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 스크린샷과 딸린 정보를 지운다. 태그 연결은 스크린샷과 함께 지워진다. */
@Component
@RequiredArgsConstructor
class ScreenshotRemover {

    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final AnalysisResultRepository analysisResultRepository;
    private final NotificationLogRepository notificationLogRepository;

    /** @return 커밋한 뒤에 지울 파일 이름 */
    @Transactional(propagation = Propagation.MANDATORY)
    String remove(Screenshot screenshot) {
        draftRepository.findById(screenshot.getId()).ifPresent(draftRepository::delete);
        analysisResultRepository.findById(screenshot.getId()).ifPresent(analysisResultRepository::delete);
        notificationLogRepository.deleteAll(notificationLogRepository.findAllByScreenshotId(screenshot.getId()));
        screenshotRepository.delete(screenshot);
        return screenshot.getFilePath();
    }
}
