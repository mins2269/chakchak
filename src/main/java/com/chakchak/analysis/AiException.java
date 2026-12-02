package com.chakchak.analysis;

/** AI 호출 실패. 메시지에 보낸 글자나 받은 응답을 담지 않는다. */
public class AiException extends RuntimeException {

    public AiException(String message) {
        super(message);
    }

    public AiException(String message, Throwable cause) {
        super(message, cause);
    }
}
