package com.chakchak.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 자동 로그인 토큰 테이블. 읽기·쓰기는 Spring Security의 JdbcTokenRepositoryImpl이 하며,
 * 이 엔티티는 같은 형식의 테이블을 만들기 위한 매핑이다.
 */
@Entity
@Table(name = "persistent_logins",
        indexes = @Index(name = "idx_persistent_logins_username", columnList = "username"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PersistentLogin {

    @Id
    @Column(length = 64)
    private String series;

    @Column(nullable = false, length = User.EMAIL_MAX_LENGTH)
    private String username;

    @Column(nullable = false, length = 64)
    private String token;

    @Column(name = "last_used", nullable = false, columnDefinition = "timestamp")
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    private Instant lastUsed;
}
