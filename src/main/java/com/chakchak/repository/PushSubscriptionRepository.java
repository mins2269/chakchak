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

    /** 본인의 구독만 지운다. */
    @Transactional
    @Modifying
    @Query("delete from PushSubscription s where s.user.id = :userId and s.endpointHash = :endpointHash")
    int deleteMine(@Param("userId") Long userId, @Param("endpointHash") String endpointHash);
}
