package com.chakchak.service;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.repository.ScreenshotRepository;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 정리를 마친 스크린샷의 만료일 지정. 사용자 모드와 AI 모드는 '정리 적용' 때 반영한다. */
@Service
@RequiredArgsConstructor
public class ExpiryService {

    private final ScreenshotRepository screenshotRepository;
    private final ApplicationEventPublisher events;

    /**
     * 바로 저장한다.
     *
     * @return 결과를 알리는 글
     * @throws ExpiryNotAvailableException 알림이 켜진 폴더의 스크린샷이 아니다.
     */
    @Transactional
    public String choose(Long userId, Long screenshotId, ExpirySelection selection) {
        Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                .orElseThrow(ScreenshotNotFoundException::new);
        if (!screenshot.isAlertListed()) {
            throw new ExpiryNotAvailableException();
        }
        screenshot.applyExpiry(selection);
        if (selection.choice() == ExpiryChoice.REGISTER) {
            events.publishEvent(new AlertRegisteredEvent(List.of(screenshotId)));
        }
        if (selection.choice() == ExpiryChoice.REGISTER) {
            return selection.date().isBefore(LocalDate.now(Screenshot.ZONE))
                    ? "지난 날짜예요." : "알림에 등록했어요.";
        }
        if (screenshot.getExpiryStatus() == ExpiryStatus.UNCONFIRMED) {
            return "확인 필요에 두었어요.";
        }
        if (screenshot.getExpiryStatus() == ExpiryStatus.NONE) {
            return selection.choice() == ExpiryChoice.NONE ? "만료일 없음으로 저장했어요." : "'만료일 없음'을 그대로 두었어요.";
        }
        return "등록한 날짜를 그대로 두었어요.";
    }
}
