package com.chakchak.service;

/** 안내하지 않은 만료일이 있어 아무것도 바꾸지 않았다. 메시지는 보여줄 경고 문구다. */
public class ExpiryWarningRequiredException extends RuntimeException {

    ExpiryWarningRequiredException(String warning) {
        super(warning);
    }
}
