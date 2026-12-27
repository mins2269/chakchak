package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionTemplate transactionTemplate;
    /** 가입을 한 번에 하나씩 처리해 동시에 가입해도 상한을 넘지 않게 한다. 서버가 한 대일 때만 맞다. */
    private final Object signUpLock = new Object();

    /** 계정 수가 이 값 이상이면 새 가입을 받지 않는다. 탈퇴한 계정은 행이 지워져 세지 않는다. */
    @Value("${app.signup.max-users}")
    private int maxUsers;

    @Transactional(readOnly = true)
    public boolean isNewAccount(Long userId) {
        return userRepository.findById(userId)
                .map(user -> user.isNewAccount(Instant.now()))
                .orElse(false);
    }

    /** 계정 번호가 같아도 다른 계정이면 다른 값(가입 시각). */
    @Transactional(readOnly = true)
    public String accountStamp(Long userId) {
        return userRepository.findById(userId)
                .map(user -> Long.toString(user.getCreatedAt().toEpochMilli()))
                .orElse("0");
    }

    public boolean isSignupFull() {
        return userRepository.count() >= maxUsers;
    }

    /**
     * 구글 계정의 사용자와 기본 카테고리를 함께 만든다. 이미 있는 구글 계정이면 만들지 않는다. (동의를 두 번 보낸 경우)
     *
     * @return 계정의 이메일
     * @throws SignupFullException     가입 인원이 가득 찼다.
     * @throws DuplicateEmailException 같은 이메일의 다른 구글 계정이 있다.
     */
    public String signUp(String googleSub, String email) {
        // 잠금은 커밋까지 잡는다. 그래야 다음 가입이 이번 계정까지 센다.
        synchronized (signUpLock) {
            return transactionTemplate.execute(status -> create(googleSub, email));
        }
    }

    private String create(String googleSub, String email) {
        User existing = userRepository.findByGoogleSub(googleSub).orElse(null);
        if (existing != null) {
            return existing.getEmail();
        }
        if (isSignupFull()) {
            throw new SignupFullException();
        }
        if (userRepository.existsByEmail(User.normalizeEmail(email))) {
            throw new DuplicateEmailException();
        }
        Instant now = Instant.now();
        User user = User.signUp(googleSub, email, now);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateEmailException();
        }
        categoryRepository.saveAll(Category.defaultsFor(user, now));
        return user.getEmail();
    }
}
