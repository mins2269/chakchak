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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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
    /** 실패한 분석을 다시 보낼 수 있는 횟수 */
    public static final int MAX_RETRIES = 1;
    /** TEXT 컬럼(한글 3바이트)에 들어가는 글자 수 */
    public static final int EXTRACTED_TEXT_MAX_LENGTH = 20_000;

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

    /** 마지막으로 폴더에 넣은 시각. '최근 정리한' 순서에 쓴다. */
    private Instant organizedAt;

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

    /** 정리 완료: 본인의 카테고리가 반드시 있고 '나중에'가 아니다. 분석 중에는 정리할 수 없다. */
    public void organize(Category newCategory) {
        Objects.requireNonNull(newCategory, "정리하려면 폴더가 필요합니다.");
        requireNotAnalyzing();
        if (!newCategory.getUser().getId().equals(user.getId())) {
            throw new IllegalArgumentException("다른 사용자의 폴더입니다.");
        }
        this.category = newCategory;
        this.status = ScreenshotStatus.ORGANIZED;
        this.later = false;
        this.organizedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        clearAnalysisRequest();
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

    /** 제목을 바꾼다. 비우면 제목이 없다. */
    /** 메모만 바꾼다. 저장해 둔 태그는 그대로 둔다. */
    public void note(String newMemo) {
        this.memo = newMemo;
    }

    public void rename(String newTitle) {
        this.title = normalizeTitle(newTitle);
    }

    /** 앞뒤 공백을 지우고 빈 값은 null로 둔다. 길이 제한을 넘으면 거절한다. */
    public static String normalizeTitle(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String stripped = input.strip();
        if (stripped.codePointCount(0, stripped.length()) > AnalysisResult.TITLE_MAX_LENGTH) {
            throw new InvalidDraftException("제목은 " + AnalysisResult.TITLE_MAX_LENGTH + "자까지 입력할 수 있습니다.");
        }
        return stripped;
    }

    /** 사용자 모드에서 정리할 수 있는 상태 */
    public boolean isSortable() {
        return status.isSortable();
    }

    /** '나중에': 미정리이며 카테고리가 없다. 확인한 만료일은 보관한다. 분석 중에는 할 수 없다. */
    public void moveToLater() {
        requireNotAnalyzing();
        this.category = null;
        this.status = ScreenshotStatus.UNORGANIZED;
        this.later = true;
        clearAnalysisRequest();
    }

    /**
     * 만료일 지정을 반영한다. '등록'은 확인한 날짜가 되고 '만료일 없음'은 없음이 된다.
     * '나중에 확인'이나 누르지 않은 경우에는 상태를 그대로 둔다. (확인한 날짜와 '만료일 없음'은 유지)
     */
    public void applyExpiry(ExpirySelection selection) {
        if (selection.choice() == ExpiryChoice.REGISTER) {
            confirmExpiry(selection.date());
        } else if (selection.choice() == ExpiryChoice.NONE) {
            markNoExpiry();
        }
    }

    /** 사용자가 확인한 만료일. 알림에는 이 날짜만 쓴다. */
    public void confirmExpiry(LocalDate date) {
        this.expiryDate = Objects.requireNonNull(date, "만료일이 필요합니다.");
        this.expiryStatus = ExpiryStatus.CONFIRMED;
    }

    /** 확인해 둔 날짜를 지우면 다시 '확인 필요'가 된다. */
    public void clearExpiry() {
        this.expiryDate = null;
        this.expiryStatus = ExpiryStatus.UNCONFIRMED;
    }

    public void markNoExpiry() {
        this.expiryDate = null;
        this.expiryStatus = ExpiryStatus.NONE;
    }

    /** 알림 탭이 다루는 항목: 알림이 켜진 폴더에 있고 사용 완료가 아니다. */
    public boolean isAlertListed() {
        return category != null && category.isAlertEnabled() && usedAt == null;
    }

    /** 확인 필요: 만료일을 확인하지 않았다. */
    public boolean needsExpiryCheck() {
        return isAlertListed() && expiryStatus == ExpiryStatus.UNCONFIRMED;
    }

    /** 확인한 만료일이 아직 지나지 않았고 사용 완료가 아니다. 폴더의 알림 설정은 보지 않는다. */
    public boolean hasPendingExpiry(LocalDate today) {
        return usedAt == null && expiryStatus == ExpiryStatus.CONFIRMED && !expiryDate.isBefore(today);
    }

    /** 만료 알림을 보낼 대상(다가오는 알림): 확인한 만료일이 오늘 이후다. */
    public boolean isAlertTarget(LocalDate today) {
        return isAlertListed() && hasPendingExpiry(today);
    }

    /** 만료된 항목: 확인한 만료일이 지났다. */
    public boolean isExpired(LocalDate today) {
        return isAlertListed() && expiryStatus == ExpiryStatus.CONFIRMED && expiryDate.isBefore(today);
    }

    /** 사용 완료: 알림을 멈춘다. 되돌릴 수 없다. 다가오는 알림의 항목만 할 수 있다. */
    public void markUsed(LocalDate today, Instant now) {
        if (!isAlertTarget(today)) {
            throw new IllegalStateException("사용 완료로 바꿀 수 없는 항목입니다.");
        }
        this.usedAt = now;
    }

    /** 09:00 발송: 만료까지 남은 날이 알림 일수 이하 */
    public boolean isAlertDue(LocalDate today, int notifyDays) {
        return isAlertTarget(today) && ChronoUnit.DAYS.between(today, expiryDate) <= notifyDays;
    }

    /** 등록 즉시 발송: 남은 날이 알림 일수보다 짧다. 그 외에는 09:00에 보낸다. */
    public boolean isAlertImmediate(LocalDate today, int notifyDays) {
        return isAlertTarget(today) && ChronoUnit.DAYS.between(today, expiryDate) < notifyDays;
    }

    /**
     * 분석을 시작한다. '나중에'였다면 해제한다.
     * 실패한 기록이 있으면 재시도이며, 1회만 허용하고 글자가 없어 실패한 경우는 허용하지 않는다.
     * 나중에 '나중에'가 되었다가 다시 보내도 재시도로 센다.
     *
     * @param previous 이 스크린샷의 기존 분석 결과. 없으면 null
     * @param requestId 이번 요청의 식별값. 늦게 도착한 응답을 가려내는 데 쓴다.
     */
    public void startAnalysis(AnalysisResult previous, String requestId, Instant now) {
        if (!status.canStartAnalysis()) {
            throw new IllegalStateException("분석할 수 없는 상태입니다: " + status);
        }
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("요청 식별값이 필요합니다.");
        }
        if (previous != null && previous.isReusable()) {
            throw new IllegalStateException("기존 제안이 있으면 분석하지 않고 바로 보여줍니다.");
        }
        boolean retry = previous != null && previous.isFailure();
        if (retry) {
            if (!previous.isRetryable()) {
                throw new AnalysisRetryNotAllowedException("글자가 없어 분석할 수 없습니다. 직접 정리해 주세요.");
            }
            if (retryCount >= MAX_RETRIES) {
                throw new AnalysisRetryNotAllowedException("다시 분석은 한 번만 할 수 있습니다. 직접 정리해 주세요.");
            }
        }
        if (retry) {
            this.retryCount++;
        }
        this.status = ScreenshotStatus.ANALYZING;
        this.later = false;
        this.category = null;
        this.analysisRequestId = requestId;
        this.analysisRequestedAt = now;
    }

    /** 기존 AI 제안을 다시 분석하지 않고 최종 확인에 올린다. '나중에'였다면 해제한다. */
    public void reviewExisting(AnalysisResult previous) {
        if (status != ScreenshotStatus.UNORGANIZED) {
            throw new IllegalStateException("검토를 대기할 수 없는 상태입니다: " + status);
        }
        if (previous == null || !previous.isReusable()) {
            throw new IllegalStateException("다시 쓸 수 있는 제안이 없습니다.");
        }
        this.status = ScreenshotStatus.REVIEW_PENDING;
        this.later = false;
        clearAnalysisRequest();
    }

    /**
     * AI 모드로 보낼 수 있는지. 새 분석, 실패한 분석의 재시도, 기존 제안 재사용이 모두 해당한다.
     * 분석 중이거나 정리를 마친 항목, 재시도할 수 없는 실패 항목은 보낼 수 없다.
     */
    public boolean canRequestAnalysis(AnalysisResult previous) {
        if (status == ScreenshotStatus.REVIEW_PENDING) {
            return previous != null && previous.isReusable();
        }
        if (!status.canStartAnalysis()) {
            return false;
        }
        if (previous != null && previous.isFailure()) {
            return previous.isRetryable() && retryCount < MAX_RETRIES;
        }
        return true;
    }

    /**
     * AI 모드로 보낸다. 기존 제안이 있으면 AI를 호출하지 않고 검토 대기로 둔다.
     *
     * @return 분석을 새로 시작했으면 true. 기존 제안을 쓰거나 이미 검토 대기이면 false
     * @throws AnalysisRetryNotAllowedException 재시도할 수 없는 실패 항목
     * @throws IllegalStateException            분석 중이거나 정리를 마친 항목
     */
    public boolean requestAnalysis(AnalysisResult previous, String requestId, Instant now) {
        if (status == ScreenshotStatus.REVIEW_PENDING && previous != null && previous.isReusable()) {
            return false;
        }
        if (status == ScreenshotStatus.UNORGANIZED && previous != null && previous.isReusable()) {
            reviewExisting(previous);
            return false;
        }
        startAnalysis(previous, requestId, now);
        return true;
    }

    /** 이 요청이 지금 진행 중인 요청인지. 아니면 늦게 도착한 응답이므로 버린다. */
    public boolean isCurrentAnalysis(String requestId) {
        return status == ScreenshotStatus.ANALYZING && analysisRequestId != null
                && analysisRequestId.equals(requestId);
    }

    /** 분석 성공: 검토 대기 */
    public void finishAnalysis(String requestId) {
        requireCurrentAnalysis(requestId);
        this.status = ScreenshotStatus.REVIEW_PENDING;
        clearAnalysisRequest();
    }

    /** 분석 실패. 재시도 횟수는 유지한다. */
    public void failAnalysis(String requestId) {
        requireCurrentAnalysis(requestId);
        this.status = ScreenshotStatus.ANALYSIS_FAILED;
        clearAnalysisRequest();
    }

    /** 분석 중이거나 검토 대기인 항목을 미정리로 되돌린다. (AI 동의 철회) */
    public void discardAnalysis() {
        if (status == ScreenshotStatus.ANALYZING || status == ScreenshotStatus.REVIEW_PENDING) {
            this.status = ScreenshotStatus.UNORGANIZED;
            clearAnalysisRequest();
        }
    }

    /** 분석을 시작한 지 limit이 지났거나 시작 시각이 없는 분석 중 항목 */
    public boolean isAnalysisStalled(Instant now, Duration limit) {
        return status == ScreenshotStatus.ANALYZING
                && (analysisRequestedAt == null || !analysisRequestedAt.plus(limit).isAfter(now));
    }

    /** OCR로 읽은 원문. 가린 글자는 저장하지 않는다. 길면 앞부분만 저장한다. */
    public void recordExtractedText(String text) {
        if (text == null || text.isBlank()) {
            this.extractedText = null;
            return;
        }
        String stripped = text.strip();
        int length = stripped.codePointCount(0, stripped.length());
        this.extractedText = length <= EXTRACTED_TEXT_MAX_LENGTH
                ? stripped
                : stripped.substring(0, stripped.offsetByCodePoints(0, EXTRACTED_TEXT_MAX_LENGTH));
    }

    public void clearExtractedText() {
        this.extractedText = null;
    }

    private void requireCurrentAnalysis(String requestId) {
        if (!isCurrentAnalysis(requestId)) {
            throw new IllegalStateException("현재 분석 요청이 아닙니다.");
        }
    }

    private void requireNotAnalyzing() {
        if (status == ScreenshotStatus.ANALYZING) {
            throw new IllegalStateException("분석 중에는 바꿀 수 없습니다.");
        }
    }

    private void clearAnalysisRequest() {
        this.analysisRequestId = null;
        this.analysisRequestedAt = null;
    }
}
