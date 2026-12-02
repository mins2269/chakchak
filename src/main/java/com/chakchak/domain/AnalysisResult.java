package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

/**
 * 스크린샷의 최신 분석 결과 하나. AI 제안이거나 실패 기록이다.
 * 제안은 '정리 적용' 전에는 스크린샷에 반영하지 않는다.
 */
@Entity
@Table(name = "analysis_result")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AnalysisResult {

    public static final int TITLE_MAX_LENGTH = 200;
    public static final int EVIDENCE_MAX_LENGTH = 1000;

    @Id
    private Long screenshotId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screenshot_id")
    private Screenshot screenshot;

    /** null이면 '해당 없음' (맞는 카테고리가 없거나, 제안한 카테고리를 지웠다.) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Category category;

    @Column(length = TITLE_MAX_LENGTH)
    private String title;

    /** 쉼표로 이은 태그 이름 */
    @Column(length = 500)
    private String tags;

    private LocalDate expiryDate;

    /** 만료일·분류의 근거가 된 문장 */
    @Column(length = EVIDENCE_MAX_LENGTH)
    private String evidence;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private AnalysisFailureReason failureReason;

    /** null이면 아직 적용하지 않은 제안 */
    private Instant appliedAt;

    @Column(nullable = false)
    private Instant createdAt;

    private AnalysisResult(Screenshot screenshot) {
        this.screenshot = screenshot;
    }

    /**
     * AI 제안을 만든다.
     *
     * @param category 제안한 카테고리. 맞는 것이 없으면 null('해당 없음')
     * @param tagInput 쉼표로 구분한 태그
     */
    public static AnalysisResult suggested(Screenshot screenshot, Category category, String title,
                                           String tagInput, LocalDate expiryDate, String evidence, Instant now) {
        AnalysisResult result = new AnalysisResult(screenshot);
        result.suggest(category, title, tagInput, expiryDate, evidence, now);
        return result;
    }

    public static AnalysisResult failed(Screenshot screenshot, AnalysisFailureReason reason, Instant now) {
        AnalysisResult result = new AnalysisResult(screenshot);
        result.fail(reason, now);
        return result;
    }

    /** 이전 결과(실패 기록 포함)를 새 제안으로 바꾼다. 규칙에 어긋나면 아무것도 바꾸지 않는다. */
    public void suggest(Category newCategory, String newTitle, String tagInput, LocalDate newExpiryDate,
                        String newEvidence, Instant now) {
        requireNotOrganized();
        if (newCategory != null && !newCategory.getUser().getId().equals(screenshot.getUser().getId())) {
            throw new IllegalArgumentException("다른 사용자의 카테고리입니다.");
        }
        String validTitle = limited(newTitle, TITLE_MAX_LENGTH, "제목");
        String validEvidence = limited(newEvidence, EVIDENCE_MAX_LENGTH, "근거 문장");
        if (newExpiryDate != null && validEvidence == null) {
            throw new IllegalArgumentException("만료일에는 근거 문장이 필요합니다.");
        }
        String validTags = String.join(",", TagNames.parse(tagInput));

        this.category = newCategory;
        this.title = validTitle;
        this.tags = validTags.isEmpty() ? null : validTags;
        this.expiryDate = newExpiryDate;
        this.evidence = validEvidence;
        this.failureReason = null;
        this.appliedAt = null;
        this.createdAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** 이전 제안을 지우고 실패 기록으로 바꾼다. */
    public void fail(AnalysisFailureReason reason, Instant now) {
        requireNotOrganized();
        this.category = null;
        this.title = null;
        this.tags = null;
        this.expiryDate = null;
        this.evidence = null;
        this.failureReason = reason;
        this.appliedAt = null;
        this.createdAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** '정리 적용'으로 스크린샷에 반영했다. 제안만 적용할 수 있다. */
    public void markApplied(Instant now) {
        if (isFailure() || isApplied()) {
            throw new IllegalStateException("적용할 수 있는 제안이 아닙니다.");
        }
        this.appliedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** 제안한 카테고리가 삭제됐다. '해당 없음'이 된다. */
    public void clearCategory() {
        this.category = null;
    }

    /** AI 동의 철회: 적용한 제안은 유지하고 근거 문장만 지운다. */
    public void discardEvidence() {
        this.evidence = null;
    }

    public boolean isFailure() {
        return failureReason != null;
    }

    public boolean isApplied() {
        return appliedAt != null;
    }

    /** AI를 다시 호출하지 않고 바로 최종 확인에 보여줄 수 있는 제안 */
    public boolean isReusable() {
        return !isFailure() && !isApplied();
    }

    /** 사용자가 '재시도'를 고를 수 있는 실패인지. 횟수 제한은 스크린샷이 본다. */
    public boolean isRetryable() {
        return isFailure() && failureReason.isRetryable();
    }

    /** 화면에 보여준 제안이 그대로인지 확인하는 값. 다시 분석하면 바뀐다. */
    public long versionToken() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, createdAt);
    }

    public List<String> tagNames() {
        return TagNames.parse(tags);
    }

    /** 정리 완료된 스크린샷의 기록은 바꾸지 않는다. 미정리로 돌아온 항목의 옛 기록은 새 분석이 대체한다. */
    private void requireNotOrganized() {
        if (screenshot.getStatus() == ScreenshotStatus.ORGANIZED) {
            throw new IllegalStateException("정리를 마친 스크린샷의 분석 결과는 바꿀 수 없습니다.");
        }
    }

    /** 앞뒤 공백을 지우고 빈 값은 null로 둔다. DB의 VARCHAR 길이처럼 글자(code point) 수로 센다. */
    private static String limited(String input, int maxLength, String label) {
        if (input == null) {
            return null;
        }
        String stripped = input.strip();
        if (stripped.codePointCount(0, stripped.length()) > maxLength) {
            throw new IllegalArgumentException(label + "은(는) " + maxLength + "자까지 저장할 수 있습니다.");
        }
        return stripped.isEmpty() ? null : stripped;
    }
}
