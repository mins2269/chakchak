package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "screenshot",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_screenshot_file_path", columnNames = "file_path"),
                @UniqueConstraint(name = "uk_screenshot_user_hash", columnNames = {"user_id", "file_hash"})
        },
        indexes = {
                @Index(name = "idx_screenshot_user_status_later", columnList = "user_id, status, later"),
                @Index(name = "idx_screenshot_user_category", columnList = "user_id, category_id"),
                @Index(name = "idx_screenshot_expiry", columnList = "expiry_status, expiry_date")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Screenshot {

    /** 날짜의 기준 시간대 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate EARLIEST_TAKEN_ON = LocalDate.of(2000, 1, 1);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false, updatable = false)
    private String filePath;

    @Column(nullable = false, updatable = false, length = 50)
    private String contentType;

    @Column(nullable = false, updatable = false, length = 64)
    private String fileHash;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private ScreenshotStatus status;

    @Column(nullable = false)
    private boolean later;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "text")
    private String extractedText;

    @Column(length = 1000)
    private String memo;

    @ManyToMany
    @JoinTable(name = "screenshot_tag",
            joinColumns = @JoinColumn(name = "screenshot_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new LinkedHashSet<>();

    @Column(nullable = false, updatable = false)
    private LocalDate takenOn;

    @Column(nullable = false, updatable = false)
    private Instant uploadedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private ExpiryStatus expiryStatus;

    private LocalDate expiryDate;

    private Instant usedAt;

    @Column(nullable = false)
    private int retryCount;

    @Column(length = 36)
    private String analysisRequestId;

    private Instant analysisRequestedAt;

    @Version
    private Long version;

    private Screenshot(User user, String filePath, String contentType, String fileHash,
                       LocalDate takenOn, Instant uploadedAt) {
        this.user = user;
        this.filePath = filePath;
        this.contentType = contentType;
        this.fileHash = fileHash;
        this.takenOn = takenOn;
        this.uploadedAt = uploadedAt;
        this.status = ScreenshotStatus.UNORGANIZED;
        this.expiryStatus = ExpiryStatus.UNCONFIRMED;
    }

    /**
     * 업로드한 스크린샷은 미정리 상태로 시작한다.
     *
     * @param lastModifiedMillis 브라우저가 알려준 파일의 수정 시각. 참고값이며 없을 수 있다.
     */
    public static Screenshot upload(User user, String filePath, String contentType, String fileHash,
                                    Long lastModifiedMillis, Instant now) {
        return new Screenshot(user, filePath, contentType, fileHash, takenOn(lastModifiedMillis, now), now);
    }

    /** 수정 시각이 없거나 이상하면(미래, 2000년 이전) 업로드일을 쓴다. */
    static LocalDate takenOn(Long lastModifiedMillis, Instant now) {
        LocalDate uploadedOn = LocalDate.ofInstant(now, ZONE);
        if (lastModifiedMillis == null || lastModifiedMillis <= 0 || lastModifiedMillis > now.toEpochMilli()) {
            return uploadedOn;
        }
        LocalDate date = LocalDate.ofInstant(Instant.ofEpochMilli(lastModifiedMillis), ZONE);
        return date.isBefore(EARLIEST_TAKEN_ON) ? uploadedOn : date;
    }

    /** 정리 완료: 본인의 카테고리가 반드시 있고 '나중에'가 아니다. */
    public void organize(Category newCategory) {
        Objects.requireNonNull(newCategory, "정리하려면 카테고리가 필요합니다.");
        if (!newCategory.getUser().getId().equals(user.getId())) {
            throw new IllegalArgumentException("다른 사용자의 카테고리입니다.");
        }
        this.category = newCategory;
        this.status = ScreenshotStatus.ORGANIZED;
        this.later = false;
    }

    /** 사용자가 적은 메모와 태그를 통째로 바꾼다. */
    public void describe(String newMemo, Collection<Tag> newTags) {
        if (newTags.stream().anyMatch(tag -> !tag.getUser().getId().equals(user.getId()))) {
            throw new IllegalArgumentException("다른 사용자의 태그입니다.");
        }
        this.memo = newMemo;
        this.tags.clear();
        this.tags.addAll(newTags);
    }

    /** 사용자 모드에서 정리할 수 있는 상태 */
    public boolean isSortable() {
        return status.isSortable();
    }

    /** '나중에': 미정리이며 카테고리가 없다. 확인한 만료일은 보관한다. */
    public void moveToLater() {
        this.category = null;
        this.status = ScreenshotStatus.UNORGANIZED;
        this.later = true;
    }
}
