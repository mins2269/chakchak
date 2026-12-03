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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 기기(브라우저) 하나의 푸시 구독. 같은 기기는 endpoint 해시로 한 행만 둔다. */
@Entity
@Table(name = "push_subscription",
        uniqueConstraints = @UniqueConstraint(name = "uk_push_subscription_endpoint", columnNames = "endpoint_hash"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = PushDevice.ENDPOINT_MAX_LENGTH)
    private String endpoint;

    @Column(nullable = false, length = 64)
    private String endpointHash;

    @Column(nullable = false, length = PushDevice.P256DH_MAX_LENGTH)
    private String p256dh;

    @Column(nullable = false, length = PushDevice.AUTH_MAX_LENGTH)
    private String auth;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private PushSubscription(User user, PushDevice device, Instant now) {
        this.createdAt = now;
        assignTo(user, device);
    }

    public static PushSubscription create(User user, PushDevice device, Instant now) {
        return new PushSubscription(user, device, now);
    }

    /** 같은 기기가 다시 구독하면 키를 바꾸고, 다른 계정이 구독하면 그 계정으로 옮긴다. */
    public void assignTo(User user, PushDevice device) {
        this.user = user;
        this.endpoint = device.endpoint();
        this.endpointHash = PushDevice.hashOf(device.endpoint());
        this.p256dh = device.p256dh();
        this.auth = device.auth();
    }

    public PushDevice device() {
        return new PushDevice(endpoint, p256dh, auth);
    }
}
