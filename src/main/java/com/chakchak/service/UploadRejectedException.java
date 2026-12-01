package com.chakchak.service;

/** 메시지는 사용자에게 그대로 보여준다. */
class UploadRejectedException extends RuntimeException {

    UploadRejectedException(String message) {
        super(message);
    }
}
