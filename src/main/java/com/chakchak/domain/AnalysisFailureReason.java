package com.chakchak.domain;

/** 분석이 실패한 이유. analysis_result에 실패 기록으로 남는다. */
public enum AnalysisFailureReason {
    /** 읽은 글자가 거의 없다. 다시 분석해도 같으므로 직접 정리만 안내한다. */
    NO_TEXT,
    OCR_FAILED,
    AI_FAILED,
    /** 요청이 많다는 응답(429)이 계속됐다. 잠시 뒤 다시 시도하면 될 수 있다. */
    RATE_LIMITED,
    /** 오늘 앱의 AI 호출 한도를 다 썼다. */
    DAILY_LIMIT,
    INVALID_RESPONSE,
    /** 분석이 멈춰 시간 안에 끝나지 않았다. */
    TIMEOUT;

    /** 사용자가 '재시도'를 고를 수 있는 실패인지 */
    public boolean isRetryable() {
        return this != NO_TEXT;
    }
}
