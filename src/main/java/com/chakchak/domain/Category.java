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
import java.util.Map;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "category",
        uniqueConstraints = @UniqueConstraint(name = "uk_category_user_name", columnNames = {"user_id", "name"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Category {

    public static final int NAME_MAX_LENGTH = 30;
    /** 새로 짓는 이름의 길이. 이미 있는 긴 이름은 그대로 둔다. */
    public static final int NEW_NAME_MAX_LENGTH = 10;
    public static final List<String> ICONS = List.of(
            "coupon", "calendar", "study", "food", "cup", "bag", "travel", "heart", "home", "card", "music", "folder");
    private static final Map<String, String> DEFAULT_ICONS = Map.of(
            "쿠폰", "coupon", "일정·신청", "calendar", "공부", "study", "맛집·장소", "food");
    private static final List<String> DEFAULT_NAMES = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");
    private static final String ALERT_DEFAULT_NAME = "쿠폰";
    /** 화면의 폴더·표시 이름과 겹쳐서 쓸 수 없다. */
    private static final Set<String> RESERVED_NAMES = Set.of("나중에", "분류 없음", "해당 없음", "미정리");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @Column(nullable = false)
    private boolean alertEnabled;

    @Column(nullable = false)
    private boolean favorite;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    /** 고른 아이콘. 고른 적이 없으면 null이고, iconKey()가 대신할 값을 정한다. */
    @Column(length = 20)
    private String icon;


    private Category(User user, String name, Instant now) {
        this.user = user;
        this.name = name;
        this.createdAt = now;
    }

    public static Category create(User user, String name, Instant now) {
        return new Category(user, validNewName(name), now);
    }

    /** 이름이 그대로면 길이 제한을 다시 묻지 않는다. */
    public void rename(String newName) {
        if (newName != null && newName.strip().equals(name)) {
            return;
        }
        this.name = validNewName(newName);
    }

    public static String validNewName(String name) {
        String valid = validName(name);
        if (valid.codePointCount(0, valid.length()) > NEW_NAME_MAX_LENGTH) {
            throw new InvalidCategoryNameException("폴더 이름은 " + NEW_NAME_MAX_LENGTH + "자까지 입력할 수 있어요.");
        }
        return valid;
    }

    /** 화면에서 고를 수 있는 값이 아니면 거절한다. */
    public void changeIcon(String newIcon) {
        if (!ICONS.contains(newIcon)) {
            throw new InvalidCategoryNameException("고를 수 없는 아이콘이에요.");
        }
        this.icon = newIcon;
    }

    public String iconKey() {
        return icon != null ? icon : DEFAULT_ICONS.getOrDefault(name, "folder");
    }

    public static String validName(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty()) {
            throw new InvalidCategoryNameException("폴더 이름을 입력해 주세요.");
        }
        // DB의 VARCHAR 길이와 같게 글자(code point) 수로 센다.
        if (stripped.codePointCount(0, stripped.length()) > NAME_MAX_LENGTH) {
            throw new InvalidCategoryNameException("폴더 이름은 " + NAME_MAX_LENGTH + "자까지 입력할 수 있습니다.");
        }
        if (RESERVED_NAMES.contains(stripped)) {
            throw new InvalidCategoryNameException("'" + stripped + "'은(는) 폴더 이름으로 쓸 수 없습니다.");
        }
        return stripped;
    }

    /** 가입할 때 만드는 기본 카테고리. '쿠폰'만 알림이 켜진 상태다. */
    public static List<Category> defaultsFor(User user, Instant now) {
        return DEFAULT_NAMES.stream()
                .map(name -> {
                    Category category = new Category(user, name, now);
                    category.alertEnabled = ALERT_DEFAULT_NAME.equals(name);
                    return category;
                })
                .toList();
    }

    public void enableAlert() {
        this.alertEnabled = true;
    }

    /** 알림만 끈다. 확인해 둔 만료일은 스크린샷에 남는다. */
    public void disableAlert() {
        this.alertEnabled = false;
    }
}
