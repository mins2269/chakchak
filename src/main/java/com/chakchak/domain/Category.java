package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "category",
        uniqueConstraints = @UniqueConstraint(name = "uk_category_user_name", columnNames = {"user_id", "name"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category {

    private static final List<String> DEFAULT_NAMES = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(nullable = false, length = 30)
    private String name;

    @Column(nullable = false)
    private boolean alertEnabled;

    @Column(nullable = false)
    private boolean favorite;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Category(User user, String name, Instant now) {
        this.user = user;
        this.name = name;
        this.createdAt = now;
    }

    /** 가입할 때 만드는 기본 카테고리. 알림은 꺼진 상태다. */
    public static List<Category> defaultsFor(User user, Instant now) {
        return DEFAULT_NAMES.stream()
                .map(name -> new Category(user, name, now))
                .toList();
    }
}
