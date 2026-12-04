package com.chakchak.repository;

import com.chakchak.domain.NotificationLog;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    boolean existsByScreenshotIdAndTargetExpiryDate(Long screenshotId, LocalDate targetExpiryDate);

    List<NotificationLog> findAllByScreenshotId(Long screenshotId);
}
