package com.chakchak.push;

public enum PushOutcome {
    SENT,
    /** 푸시 서비스가 더는 쓸 수 없다고 답한 구독. 지운다. */
    EXPIRED,
    FAILED
}
