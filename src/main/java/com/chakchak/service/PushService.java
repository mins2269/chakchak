package com.chakchak.service;

import com.chakchak.domain.PushDevice;
import com.chakchak.domain.PushSubscription;
import com.chakchak.dto.PushDeviceState;
import com.chakchak.dto.PushPage;
import com.chakchak.dto.PushTestResult;
import com.chakchak.push.PushOutcome;
import com.chakchak.push.PushSender;
import com.chakchak.repository.PushSubscriptionRepository;
import com.chakchak.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class PushService {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final PushSubscriptionRepository subscriptionRepository;
    private final UserRepository userRepository;
    private final PushSender pushSender;

    public PushPage page(Long userId) {
        return new PushPage(pushSender.isConfigured(), pushSender.publicKey(),
                subscriptionRepository.countByUserId(userId));
    }

    /** 알림 화면이 기기 수와 버튼 상태를 바꿀 때 쓴다. */
    public PushDeviceState state(Long userId, String endpoint) {
        boolean registered = endpoint != null
                && subscriptionRepository.existsByUserIdAndEndpointHash(userId, PushDevice.hashOf(endpoint));
        return new PushDeviceState(registered, subscriptionRepository.countByUserId(userId));
    }

    /** 이 기기를 로그인한 사용자의 구독으로 저장한다. 다른 계정의 구독이었으면 옮긴다. */
    @Transactional
    public void subscribe(Long userId, String endpoint, String p256dh, String auth) {
        PushDevice device = new PushDevice(endpoint, p256dh, auth);
        subscriptionRepository.findByEndpointHash(PushDevice.hashOf(endpoint)).ifPresentOrElse(
                existing -> existing.assignTo(userRepository.getReferenceById(userId), device),
                () -> subscriptionRepository.save(PushSubscription.create(
                        userRepository.getReferenceById(userId), device, Instant.now())));
    }

    /** 로그아웃한 기기의 구독만 지운다. 다른 사용자의 구독은 지우지 않는다. */
    public void removeDevice(Long userId, String endpoint) {
        subscriptionRepository.deleteMine(userId, PushDevice.hashOf(endpoint));
    }

    /**
     * 로그인한 사용자가 쓰고 있는 기기에 다른 계정의 구독이 남아 있으면 지운다. 옮겨 오지는 않으며,
     * 이 계정이 알림을 받으려면 '알림 허용'을 눌러야 한다.
     */
    public void releaseFromOthers(Long userId, String endpoint) {
        subscriptionRepository.deleteOthers(userId, PushDevice.hashOf(endpoint));
    }

    /**
     * 본인 계정에 등록한 기기에만 시험 알림을 보낸다.
     * 전송이 느릴 수 있어 트랜잭션 밖에서 보낸다.
     */
    public PushTestResult sendTest(Long userId) {
        if (!pushSender.isConfigured()) {
            throw new PushNotConfiguredException();
        }
        List<PushDevice> devices = subscriptionRepository.findByUserIdOrderById(userId).stream()
                .map(PushSubscription::device).toList();
        String payload = MAPPER.writeValueAsString(
                Map.of("title", "퍼키", "body", "테스트 알림이 도착했어요.", "url", "/"));
        int sent = 0;
        int expired = 0;
        int failed = 0;
        for (PushDevice device : devices) {
            PushOutcome outcome = pushSender.send(device, payload);
            if (outcome == PushOutcome.SENT) {
                sent++;
            } else if (outcome == PushOutcome.EXPIRED) {
                removeDevice(userId, device.endpoint());
                expired++;
            } else {
                failed++;
            }
        }
        return new PushTestResult(sent, expired, failed);
    }
}
