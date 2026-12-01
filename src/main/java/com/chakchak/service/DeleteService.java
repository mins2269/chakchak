package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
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

    /** 서비스의 이미지와 정보만 지운다. 파일은 커밋한 뒤에 지운다. */
    public void delete(Long userId, Long screenshotId) {
        String filePath = transactionTemplate.execute(status -> {
            userRepository.findByIdForUpdate(userId).orElseThrow();
            Screenshot screenshot = screenshotRepository.findForUpdate(screenshotId, userId)
                    .orElseThrow(ScreenshotNotFoundException::new);
            return screenshotRemover.remove(screenshot);
        });
        fileStorage.delete(filePath);
    }
}
