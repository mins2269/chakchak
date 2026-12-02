package com.chakchak.service;

/** 분석 요청을 받아들일 수 없다. 아무것도 바꾸지 않았다. */
public class AnalysisRequestException extends RuntimeException {

    public AnalysisRequestException(String message) {
        super(message);
    }

    /** 다른 탭·기기에서 먼저 처리했거나, 없는 항목이거나 다른 사용자의 항목이다. 구분해 알려주지 않는다. */
    static AnalysisRequestException changed() {
        return new AnalysisRequestException("선택한 항목의 상태가 바뀌었어요. 목록을 새로 불러와 다시 선택해 주세요.");
    }
}
