package com.chakchak.service;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.PushSubscriptionRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.TagRepository;
import com.chakchak.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 회원 탈퇴: 사용자의 모든 행을 한 트랜잭션에서 지우고, 이미지 파일은 커밋한 뒤에 지운다.
 * 추출한 글자는 스크린샷 행에, 임시 저장·분석 결과·발송 기록·태그 연결은 스크린샷과 함께 지워진다. 썸네일 파일은 만들지 않는다.
 * link 테이블은 아직 기능이 없어 행이 없다. 링크를 만들 때 여기에 삭제를 더한다.
 */
@Service
@RequiredArgsConstructor
public class AccountDeletionService {

    /** BCrypt가 받는 비밀번호의 최대 바이트 */
    private static final int PASSWORD_MAX_BYTES = 72;

    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final TagRepository tagRepository;
    private final CategoryRepository categoryRepository;
    private final PushSubscriptionRepository subscriptionRepository;
    private final PersistentTokenRepository tokenRepository;
    private final ScreenshotRemover screenshotRemover;
    private final FileStorage fileStorage;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;

    /** @throws WrongPasswordException 비밀번호가 맞지 않는다. 아무것도 지우지 않는다. */
    public void delete(Long userId, String password) {
        List<String> files = transactionTemplate.execute(status -> {
            // 사용자, 스크린샷의 순서로 잠가 업로드·정리·분석과 겹치지 않게 한다.
            User user = userRepository.findByIdForUpdate(userId).orElseThrow();
            if (!matches(password, user)) {
                throw new WrongPasswordException();
            }
            List<Screenshot> screenshots = screenshotRepository.findAllByUserIdForUpdate(userId);
            List<String> paths = screenshots.stream().map(screenshotRemover::remove).toList();
            screenshotRepository.flush();
            tagRepository.deleteAll(tagRepository.findAllByUserId(userId));
            categoryRepository.deleteAll(categoryRepository.findAllByUserIdOrderById(userId));
            subscriptionRepository.deleteAll(subscriptionRepository.findByUserIdOrderById(userId));
            tokenRepository.removeUserTokens(user.getEmail());
            userRepository.delete(user);
            userRepository.flush();
            return paths;
        });
        // 커밋에 실패하면 위에서 예외가 나므로 파일은 남는다.
        files.forEach(fileStorage::delete);
    }

    private boolean matches(String password, User user) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length <= PASSWORD_MAX_BYTES
                && passwordEncoder.matches(password, user.getPasswordHash());
    }
}
