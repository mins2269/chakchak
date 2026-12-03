package com.chakchak.push;

import com.chakchak.domain.PushDevice;

public interface PushSender {

    /** VAPID 키가 설정돼 있는지 */
    boolean isConfigured();

    /** 브라우저가 구독할 때 쓰는 공개키. 설정이 없으면 빈 문자열 */
    String publicKey();

    /** @param payload service worker(sw.js)가 읽는 JSON */
    PushOutcome send(PushDevice device, String payload);
}
