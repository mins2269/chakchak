package com.chakchak.analysis;

/** AI 응답을 쓸 수 없다. 메시지에 응답 내용을 담지 않는다. */
public class InvalidAiResponseException extends RuntimeException {

    public InvalidAiResponseException(String message) {
        super(message);
    }
}
