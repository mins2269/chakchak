package com.chakchak.repository;

import com.chakchak.domain.PushSubscription;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    Optional<PushSubscription> findByEndpointHash(String endpointHash);

    List<PushSubscription> findByUserIdOrderById(Long userId);

    long countByUserId(Long userId);

    boolean existsByUserIdAndEndpointHash(Long userId, String endpointHash);

    /** 이 기기의 구독이 다른 사용자의 것이면 지운다. 본인의 구독은 남긴다. */
    @Transactional
    @Modifying
    @Query("delete from PushSubscription s where s.user.id <> :userId and s.endpointHash = :endpointHash")
    int deleteOthers(@Param("userId") Long userId, @Param("endpointHash") String endpointHash);

    /** 본인의 구독만 지운다. */
    @Transactional
    @Modifying
    @Query("delete from PushSubscription s where s.user.id = :userId and s.endpointHash = :endpointHash")
    int deleteMine(@Param("userId") Long userId, @Param("endpointHash") String endpointHash);
}
