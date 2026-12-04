package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.domain.User;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public boolean isNewAccount(Long userId) {
        return userRepository.findById(userId)
                .map(user -> user.isNewAccount(Instant.now()))
                .orElse(false);
    }

    /** 사용자와 기본 카테고리를 함께 만든다. */
    @Transactional
    public void signUp(String email, String rawPassword) {
        if (userRepository.existsByEmail(User.normalizeEmail(email))) {
            throw new DuplicateEmailException();
        }
        Instant now = Instant.now();
        User user = User.signUp(email, passwordEncoder.encode(rawPassword), now);
        try {
            // 동시에 가입한 경우는 유니크 제약으로 걸러낸다.
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateEmailException();
        }
        categoryRepository.saveAll(Category.defaultsFor(user, now));
    }
}
