package com.chakchak.analysis;

/** 잠시 뒤 다시 시도하면 될 수 있는 오류 */
public class AiTransientException extends AiException {

    public AiTransientException(String message) {
        super(message);
    }
}
