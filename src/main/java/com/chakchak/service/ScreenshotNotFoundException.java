package com.chakchak.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** 없는 스크린샷과 다른 사용자의 스크린샷을 구분하지 않는다. */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class ScreenshotNotFoundException extends RuntimeException {
}
