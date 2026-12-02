package com.chakchak.analysis;

/** 요청이 많다는 응답(HTTP 429). 잠시 뒤 다시 시도하면 될 수 있다. */
public class AiRateLimitedException extends AiTransientException {

    public AiRateLimitedException(String message) {
        super(message);
    }
}
