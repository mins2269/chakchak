package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 만료 알림의 발송 기록. 스크린샷의 만료일 하나에 한 행이며, 같은 만료일은 다시 보내지 않는다. */
@Entity
@Table(name = "notification_log",
        uniqueConstraints = @UniqueConstraint(name = "uk_notification_log_expiry",
                columnNames = {"screenshot_id", "target_expiry_date"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screenshot_id", nullable = false, updatable = false)
    private Screenshot screenshot;

    @Column(nullable = false, updatable = false)
    private LocalDate targetExpiryDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private NotificationStatus status;

    @Column(nullable = false)
    private int attemptCount;

    private Instant lastAttemptedAt;

    private Instant sentAt;

    private NotificationLog(Screenshot screenshot, Instant now) {
        this.screenshot = screenshot;
        this.targetExpiryDate = screenshot.getExpiryDate();
        this.status = NotificationStatus.PENDING;
        this.attemptCount = 1;
        this.lastAttemptedAt = now;
    }

    /** 보내기 직전에 남긴다. */
    public static NotificationLog start(Screenshot screenshot, Instant now) {
        return new NotificationLog(screenshot, now);
    }

    /** 실패한 기기에 다시 보내기 직전에 남긴다. 같은 행을 쓴다. */
    public void retry(Instant now) {
        this.attemptCount++;
        this.lastAttemptedAt = now;
    }

    /** 여러 기기 중 한 곳이라도 성공하면 보낸 것이다. */
    public void markSent(Instant now) {
        this.status = NotificationStatus.SENT;
        this.sentAt = now;
    }

    public void markFailed() {
        this.status = NotificationStatus.FAILED;
    }
}
