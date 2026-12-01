package com.chakchak.domain;

/** 메시지는 사용자에게 그대로 보여준다. */
public class InvalidCategoryNameException extends RuntimeException {

    public InvalidCategoryNameException(String message) {
        super(message);
    }
}
