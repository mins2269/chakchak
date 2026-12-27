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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

/** 사용자 모드의 임시 저장. 스크린샷당 하나이며, 스크린샷에는 '정리 적용' 때 반영한다. */
@Entity
@Table(name = "draft")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Draft {

    public static final int MEMO_MAX_LENGTH = 1000;

    @Id
    private Long screenshotId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screenshot_id")
    private Screenshot screenshot;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Category category;

    @Column(length = 200)
    private String title;

    @Column(length = MEMO_MAX_LENGTH)
    private String memo;

    /** 쉼표로 이은 태그 이름 */
    @Column(length = 500)
    private String tags;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private ExpiryChoice expiryChoice;

    private LocalDate expiryDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private DraftAction action;

    @Column(nullable = false)
    private Instant updatedAt;

    private Draft(Screenshot screenshot) {
        this.screenshot = screenshot;
        this.action = DraftAction.ORGANIZE;
    }

    public static Draft of(Screenshot screenshot) {
        return new Draft(screenshot);
    }

    /** 입력값 전체를 바꾼다. 규칙에 어긋나면 아무것도 바꾸지 않는다. */
    public void write(Category newCategory, String tagInput, String memoInput, DraftAction newAction,
                      ExpirySelection expiry, Instant now) {
        if (newCategory != null && !newCategory.getUser().getId().equals(screenshot.getUser().getId())) {
            throw new IllegalArgumentException("다른 사용자의 폴더입니다.");
        }
        String newTags = String.join(",", TagNames.parse(tagInput));
        String newMemo = normalizeMemo(memoInput);
        this.category = newCategory;
        this.tags = newTags.isEmpty() ? null : newTags;
        this.memo = newMemo;
        this.action = newAction;
        this.expiryChoice = expiry.choice();
        this.expiryDate = expiry.date();
        // DB에 저장하는 정밀도에 맞춘다.
        this.updatedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** 퍼키의 제안을 '고치기'에서 바꾼 값. 규칙에 어긋나면 아무것도 바꾸지 않는다. */
    public void edit(Category newCategory, String titleInput, String memoInput, DraftAction newAction,
                     ExpirySelection expiry, Instant now) {
        if (newCategory != null && !newCategory.getUser().getId().equals(screenshot.getUser().getId())) {
            throw new IllegalArgumentException("다른 사용자의 폴더입니다.");
        }
        String newTitle = Screenshot.normalizeTitle(titleInput);
        String newMemo = normalizeMemo(memoInput);
        this.category = newCategory;
        this.title = newTitle;
        this.memo = newMemo;
        this.action = newAction;
        this.expiryChoice = expiry.choice();
        this.expiryDate = expiry.date();
        this.updatedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** 결과 화면에서 본 내용이 그대로인지 확인하는 값 */
    public long versionToken() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, updatedAt);
    }

    public ExpirySelection expirySelection() {
        return new ExpirySelection(expiryChoice, expiryDate);
    }

    public void clearCategory() {
        this.category = null;
    }

    /** 남길 입력이 없으면 저장하지 않는다. */
    public boolean isEmpty() {
        return action == DraftAction.ORGANIZE && category == null && tags == null && memo == null
                && title == null && expiryChoice == null && expiryDate == null;
    }

    /** 앞뒤 공백을 지우고 빈 값은 null로 둔다. 길이 제한을 넘으면 거절한다. */
    public static String normalizeMemo(String input) {
        if (input == null) {
            return null;
        }
        String memo = input.replace("\r\n", "\n").strip();
        if (memo.codePointCount(0, memo.length()) > MEMO_MAX_LENGTH) {
            throw new InvalidDraftException("메모는 " + MEMO_MAX_LENGTH + "자까지 입력할 수 있습니다.");
        }
        return memo.isEmpty() ? null : memo;
    }
}
