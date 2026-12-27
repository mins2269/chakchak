package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_email", columnNames = "email"),
        @UniqueConstraint(name = "uk_users_google_sub", columnNames = "google_sub")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    public static final int EMAIL_MAX_LENGTH = 254;
    private static final int DEFAULT_NOTIFY_DAYS = 3;
    private static final Duration NEW_ACCOUNT_PERIOD = Duration.ofDays(7);
    public static final int MIN_NOTIFY_DAYS = 1;
    public static final int MAX_NOTIFY_DAYS = 30;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = EMAIL_MAX_LENGTH)
    private String email;

    /** 구글 계정의 고유 번호(sub). 계정은 이 값으로 찾는다. 대소문자를 구분한다. */
    @Column(nullable = false, updatable = false, columnDefinition = "varchar(255) character set ascii collate ascii_bin")
    private String googleSub;

    @Column(nullable = false)
    private Instant storageAgreedAt;

    private Instant aiAgreedAt;

    @Column(nullable = false)
    private int notifyDays;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private User(String googleSub, String email, Instant now) {
        this.email = email;
        this.googleSub = googleSub;
        this.storageAgreedAt = now;
        this.notifyDays = DEFAULT_NOTIFY_DAYS;
        this.createdAt = now;
    }

    /** 이미지 저장 동의를 받은 가입자를 만든다. */
    public static User signUp(String googleSub, String email, Instant now) {
        return new User(googleSub, normalizeEmail(email), now);
    }

    /** 만료 며칠 전에 알릴지. 사용자당 하나다. */
    public void changeNotifyDays(int days) {
        if (days < MIN_NOTIFY_DAYS || days > MAX_NOTIFY_DAYS) {
            throw new InvalidNotifyDaysException();
        }
        this.notifyDays = days;
    }

    /** AI 분석 동의. 이미 동의했으면 처음 동의한 시각을 유지한다. */
    public void agreeToAi(Instant now) {
        if (aiAgreedAt == null) {
            this.aiAgreedAt = now;
        }
    }

    /** 동의 철회. 읽은 글자와 적용 전 제안은 서비스가 지운다. */
    public void withdrawAi() {
        this.aiAgreedAt = null;
    }

    public boolean hasAgreedToAi() {
        return aiAgreedAt != null;
    }

    /** 가입 7일 이내. 첫 방문 탭 안내의 대상이다. */
    public boolean isNewAccount(Instant now) {
        return now.isBefore(createdAt.plus(NEW_ACCOUNT_PERIOD));
    }

    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
