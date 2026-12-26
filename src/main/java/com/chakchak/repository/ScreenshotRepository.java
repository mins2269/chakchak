package com.chakchak.repository;

import com.chakchak.domain.ExpiryStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.ScreenshotStatus;
import com.chakchak.dto.FolderActivity;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScreenshotRepository
        extends JpaRepository<Screenshot, Long>, JpaSpecificationExecutor<Screenshot> {

    Optional<Screenshot> findByIdAndUserId(Long id, Long userId);

    /** 같은 스크린샷의 저장을 순서대로 처리한다. 트랜잭션의 첫 조회로 호출한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Screenshot s where s.id = :id and s.user.id = :userId")
    Optional<Screenshot> findForUpdate(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 분석 처리처럼 사용자를 거치지 않는 작업이 같은 스크린샷을 한 번에 하나씩 처리하게 한다.
     * 트랜잭션의 첫 조회로 호출한다. 요청한 사용자의 소유 확인은 요청을 받을 때 했다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Screenshot s where s.id = :id")
    Optional<Screenshot> findByIdForUpdate(@Param("id") Long id);

    /** 오래 전에 올린 것부터 */
    List<Screenshot> findAllByUserIdAndLaterAndStatusInOrderByUploadedAtAscIdAsc(
            Long userId, boolean later, Collection<ScreenshotStatus> statuses);

    /** 폴더 안: 최근에 찍은 것부터. 촬영일 정보가 없던 사진의 촬영일은 올린 날이다. */
    List<Screenshot> findAllByUserIdAndCategoryIdOrderByTakenOnDescUploadedAtDescIdDesc(Long userId, Long categoryId);

    List<Screenshot> findAllByUserIdAndLaterTrueOrderByTakenOnDescUploadedAtDescIdDesc(Long userId);

    long countByUserIdAndCategoryId(Long userId, Long categoryId);

    /** 폴더에서 가장 최근에 올린 본인의 스크린샷 */
    Optional<Screenshot> findFirstByUserIdAndCategoryIdOrderByUploadedAtDescIdDesc(Long userId, Long categoryId);

    /** 사진이 있는 카테고리를 가장 최근에 올린 사진 순으로 */
    @Query("""
            select new com.chakchak.dto.FolderActivity(c.id, c.name, count(s), max(s.uploadedAt))
            from Screenshot s join s.category c
            where s.user.id = :userId
            group by c.id, c.name
            order by max(s.uploadedAt) desc, c.id desc""")
    List<FolderActivity> findFolderActivities(@Param("userId") Long userId);

    long countByUserIdAndLaterTrue(Long userId);

    List<Screenshot> findAllByCategoryId(Long categoryId);

    List<Screenshot> findAllByCategoryIdAndExpiryStatus(Long categoryId, ExpiryStatus expiryStatus);

    /** AI 동의 철회: 사용자의 모든 스크린샷을 잠근다. 분석 처리의 저장과 겹치지 않게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Screenshot s where s.user.id = :userId order by s.id")
    List<Screenshot> findAllByUserIdForUpdate(@Param("userId") Long userId);

    /** 알림 탭: 알림이 켜진 폴더의 사용 완료가 아닌 항목. 최근에 올린 것부터. */
    @Query("""
            select s from Screenshot s join fetch s.category c
            where s.user.id = :userId and c.alertEnabled = true and s.usedAt is null
            order by s.uploadedAt desc, s.id desc""")
    List<Screenshot> findAlertListed(@Param("userId") Long userId);

    /** 09:00 발송의 후보. 사용자마다 다른 알림 일수는 보내기 전에 다시 확인한다. */
    @Query("""
            select s.id from Screenshot s join s.category c
            where c.alertEnabled = true and s.usedAt is null
              and s.expiryStatus = com.chakchak.domain.ExpiryStatus.CONFIRMED
              and s.expiryDate between :from and :to
              and not exists (select 1 from NotificationLog n
                              where n.screenshot = s and n.targetExpiryDate = s.expiryDate)
            order by s.expiryDate, s.id""")
    List<Long> findAlertCandidateIds(@Param("from") LocalDate from, @Param("to") LocalDate to);

    boolean existsByUserIdAndFileHash(Long userId, String fileHash);

    long countByUserId(Long userId);

    long countByUserIdAndStatus(Long userId, ScreenshotStatus status);

    @Query("select s.id from Screenshot s where s.user.id = :userId and s.status = :status")
    List<Long> findIdsByUserIdAndStatus(@Param("userId") Long userId, @Param("status") ScreenshotStatus status);

    List<Screenshot> findAllByStatus(ScreenshotStatus status);

    /** 오래 전에 올린 것부터 */
    List<Screenshot> findAllByUserIdAndStatusOrderByUploadedAtAscIdAsc(Long userId, ScreenshotStatus status);

    /** 소유자 확인을 함께 한다. */
    List<Screenshot> findAllByUserIdAndIdIn(Long userId, Collection<Long> ids);

    /** '나중에' 여부로 나눠, 주어진 상태가 아닌 항목. 오래 전에 올린 것부터. '미정리' 조회에 쓴다. */
    List<Screenshot> findAllByUserIdAndLaterAndStatusNotOrderByUploadedAtAscIdAsc(
            Long userId, boolean later, ScreenshotStatus status);

    /** 주어진 상태가 아닌 항목. 오래 전에 올린 것부터. '미정리' 조회에 쓴다. */
    List<Screenshot> findAllByUserIdAndStatusNotOrderByUploadedAtAscIdAsc(Long userId, ScreenshotStatus status);

    /** 주어진 상태의 항목. 오래 전에 올린 것부터. */
    List<Screenshot> findAllByUserIdAndStatusInOrderByUploadedAtAscIdAsc(Long userId, Collection<ScreenshotStatus> statuses);
}
