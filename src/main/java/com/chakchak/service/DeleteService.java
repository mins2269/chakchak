package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class DeleteService {

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final TransactionTemplate transactionTemplate;

    /** 만료일 경고를 거치지 않는 삭제 */
    public void delete(Long userId, Long screenshotId) {
        delete(userId, screenshotId, 1);
    }

    /**
     * 서비스의 이미지와 정보만 지운다. 파일은 커밋한 뒤에 지운다.
     *
     * @param seen 화면에서 경고한 만료일 장수(0 또는 1)
     * @throws ExpiryWarningRequiredException 경고하지 않은 만료일이 있다.
     */
    public void delete(Long userId, Long screenshotId, int seen) {
        String filePath = transactionTemplate.execute(status -> {
            userRepository.findByIdForUpdate(userId).orElseThrow();
            Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                    .orElseThrow(ScreenshotNotFoundException::new);
            ExpiryWarning.requireSeenBeforeDeleting(List.of(screenshot), seen);
            return screenshotRemover.remove(screenshot);
        });
        fileStorage.delete(filePath);
    }
}
