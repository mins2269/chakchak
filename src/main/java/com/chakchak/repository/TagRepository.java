package com.chakchak.repository;

import com.chakchak.domain.Tag;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TagRepository extends JpaRepository<Tag, Long> {

    /** 이름 비교는 DB 정렬 규칙에 따라 대소문자를 구분하지 않는다. */
    Optional<Tag> findByUserIdAndName(Long userId, String name);

    List<Tag> findAllByUserId(Long userId);
}
