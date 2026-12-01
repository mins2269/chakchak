package com.chakchak.service;

import com.chakchak.domain.Category;
import com.chakchak.dto.CategoryResponse;
import com.chakchak.repository.CategoryRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public List<CategoryResponse> findMine(Long userId) {
        return categoryRepository.findAllByUserIdOrderById(userId).stream()
                .map(category -> new CategoryResponse(category.getId(), category.getName()))
                .toList();
    }

    /** category를 연결하는 모든 요청은 이 메서드로 소유자를 확인한다. */
    public Category getOwned(Long userId, Long categoryId) {
        return categoryRepository.findByIdAndUserId(categoryId, userId)
                .orElseThrow(CategoryNotFoundException::new);
    }
}
