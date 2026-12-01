package com.chakchak.repository;

import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScreenshotRepository extends JpaRepository<Screenshot, Long> {

    Optional<Screenshot> findByIdAndUserId(Long id, Long userId);

    /** 같은 스크린샷의 저장을 순서대로 처리한다. 트랜잭션의 첫 조회로 호출한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Screenshot s where s.id = :id and s.user.id = :userId")
    Optional<Screenshot> findForUpdate(@Param("id") Long id, @Param("userId") Long userId);

    /** 오래 전에 올린 것부터 */
    List<Screenshot> findAllByUserIdAndLaterAndStatusInOrderByUploadedAtAscIdAsc(
            Long userId, boolean later, Collection<ScreenshotStatus> statuses);

    List<Screenshot> findAllByUserIdAndCategoryIdOrderByUploadedAtDescIdDesc(Long userId, Long categoryId);

    List<Screenshot> findAllByUserIdAndLaterTrueOrderByUploadedAtDescIdDesc(Long userId);

    long countByUserIdAndCategoryId(Long userId, Long categoryId);

    long countByUserIdAndLaterTrue(Long userId);

    List<Screenshot> findAllByCategoryId(Long categoryId);

    boolean existsByUserIdAndFileHash(Long userId, String fileHash);

    long countByUserId(Long userId);

    long countByUserIdAndStatus(Long userId, ScreenshotStatus status);

    /** 홈의 미정리 폴더: 정리 완료가 아니고 '나중에'가 아닌 항목 */
    long countByUserIdAndStatusNotAndLaterFalse(Long userId, ScreenshotStatus status);
}
