package com.chakchak.repository;

import com.chakchak.domain.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByUserIdOrderById(Long userId);

    Optional<Category> findByIdAndUserId(Long id, Long userId);

    /** 이름 비교는 DB 정렬 규칙에 따라 대소문자를 구분하지 않는다. */
    boolean existsByUserIdAndName(Long userId, String name);

    boolean existsByUserIdAndNameAndIdNot(Long userId, String name, Long id);
}
