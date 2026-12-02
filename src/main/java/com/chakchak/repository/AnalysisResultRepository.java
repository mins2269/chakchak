package com.chakchak.repository;

import com.chakchak.domain.AnalysisResult;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 소유자는 스크린샷을 먼저 조회해 확인한다. */
public interface AnalysisResultRepository extends JpaRepository<AnalysisResult, Long> {

    List<AnalysisResult> findAllByScreenshotIdIn(Collection<Long> screenshotIds);

    List<AnalysisResult> findAllByCategoryId(Long categoryId);
}
