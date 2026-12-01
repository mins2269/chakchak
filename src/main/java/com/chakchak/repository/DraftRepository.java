package com.chakchak.repository;

import com.chakchak.domain.Draft;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 소유자는 스크린샷을 먼저 조회해 확인한다. */
public interface DraftRepository extends JpaRepository<Draft, Long> {

    List<Draft> findAllByScreenshotIdIn(Collection<Long> screenshotIds);

    List<Draft> findAllByCategoryId(Long categoryId);
}
