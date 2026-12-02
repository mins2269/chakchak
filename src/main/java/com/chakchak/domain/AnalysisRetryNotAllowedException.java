package com.chakchak.domain;

/** 재분석은 실패한 경우에 1회만 할 수 있고, 글자가 없어 실패한 경우에는 할 수 없다. */
public class AnalysisRetryNotAllowedException extends RuntimeException {

    public AnalysisRetryNotAllowedException(String message) {
        super(message);
    }
}
