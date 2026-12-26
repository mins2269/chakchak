package com.chakchak.controller;

import jakarta.servlet.http.HttpSession;

import java.util.List;
import java.util.stream.Collectors;

/** 정리 결과에서 사진을 열었다가 뒤로 갈 때 돌아갈 주소. 세션에 둔다. */
final class DoneReturn {

    private static final String KEY = "organizeDoneUrl";

    private DoneReturn() {
    }

    static void remember(HttpSession session, List<Long> items) {
        session.setAttribute(KEY, "/organize/done?" + items.stream()
                .map(id -> "item=" + id)
                .collect(Collectors.joining("&")));
    }

    /** @return 기억한 것이 없으면 홈 */
    static String url(HttpSession session) {
        return session.getAttribute(KEY) instanceof String url ? url : "/";
    }
}
