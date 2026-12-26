package com.chakchak.service;

import com.chakchak.domain.AnalysisResult;
import com.chakchak.domain.Category;
import com.chakchak.domain.Draft;
import com.chakchak.domain.Screenshot;
import com.chakchak.dto.CategoryResponse;
import com.chakchak.repository.AnalysisResultRepository;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.DraftRepository;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final ScreenshotRepository screenshotRepository;
    private final DraftRepository draftRepository;
    private final AnalysisResultRepository analysisResultRepository;

    public List<CategoryResponse> findMine(Long userId) {
        return categoryRepository.findAllByUserIdOrderById(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    public CategoryResponse findOne(Long userId, Long categoryId) {
        return toResponse(getOwned(userId, categoryId));
    }

    @Transactional
    public void add(Long userId, String name) {
        create(userId, name);
    }

    /** 아이콘과 알림까지 한 번에 정해 만든다. 새 폴더에는 사진이 없으므로 다시 알릴 것이 없다. */
    @Transactional
    public void add(Long userId, String name, String icon, boolean alert) {
        Category category = create(userId, name);
        if (icon != null) {
            category.changeIcon(icon);
        }
        if (alert) {
            category.enableAlert();
        }
    }

    private Category create(Long userId, String name) {
        String validName = Category.validNewName(name);
        if (categoryRepository.existsByUserIdAndName(userId, validName)) {
            throw new DuplicateCategoryNameException();
        }
        Category category = Category.create(userRepository.getReferenceById(userId), validName, Instant.now());
        try {
            return categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            // 같은 이름을 동시에 추가한 경우
            throw new DuplicateCategoryNameException();
        }
    }

    @Transactional
    public void rename(Long userId, Long categoryId, String name) {
        Category category = getOwned(userId, categoryId);
        String stripped = name == null ? "" : name.strip();
        if (categoryRepository.existsByUserIdAndNameAndIdNot(userId, stripped, categoryId)) {
            throw new DuplicateCategoryNameException();
        }
        category.rename(name);
        try {
            categoryRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateCategoryNameException();
        }
    }

    /** 소속 스크린샷은 지우지 않고 '나중에'로 옮기고, 임시 저장의 선택을 비운 뒤 카테고리를 지운다. */
    @Transactional
    public void delete(Long userId, Long categoryId) {
        // 정리 적용·삭제와 겹치지 않게 한다. 트랜잭션의 첫 조회여야 한다.
        userRepository.findByIdForUpdate(userId).orElseThrow();
        Category category = getOwned(userId, categoryId);
        screenshotRepository.findAllByCategoryId(category.getId()).forEach(Screenshot::moveToLater);
        for (Draft draft : draftRepository.findAllByCategoryId(category.getId())) {
            draft.clearCategory();
            if (draft.isEmpty()) {
                draftRepository.delete(draft);
            }
        }
        // 제안한 카테고리가 사라지면 '해당 없음'이 된다.
        analysisResultRepository.findAllByCategoryId(category.getId()).forEach(AnalysisResult::clearCategory);
        categoryRepository.delete(category);
    }

    /** category를 연결하는 모든 요청은 이 메서드로 소유자를 확인한다. */
    public Category getOwned(Long userId, Long categoryId) {
        return categoryRepository.findByIdAndUserId(categoryId, userId)
                .orElseThrow(CategoryNotFoundException::new);
    }

    private CategoryResponse toResponse(Category category) {
        return new CategoryResponse(category.getId(), category.getName(), category.isAlertEnabled(), category.iconKey());
    }
}
