package com.chakchak.googletest;

import java.io.Serializable;

/**
 * 구글에 다녀온 결과. 이 브라우저의 세션에만 두고 저장하거나 로그에 남기지 않는다.
 *
 * @param success     구글 로그인이 끝났는지
 * @param sessionKept 떠날 때의 세션으로 돌아왔는지
 * @param detail      성공하면 가린 이메일, 실패하면 오류 코드
 */
record GoogleTestResult(boolean success, boolean sessionKept, String detail) implements Serializable {

    static final String SESSION_KEY = GoogleTestResult.class.getName();
    /** 구글로 떠나기 전에 세션에 남기는 표시 */
    static final String MARKER_KEY = SESSION_KEY + ".marker";
}
