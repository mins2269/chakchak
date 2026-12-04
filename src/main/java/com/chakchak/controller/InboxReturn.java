package com.chakchak.controller;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 알림 탭에서 펼쳐 둔 구역을 세션에 기억해, 상세나 확인 화면에 다녀온 뒤 같은 모습으로 돌아간다.
 * 끝의 #return은 보던 스크롤 위치를 되살리라는 표시다. (keep-scroll.js)
 */
final class InboxReturn {

    private static final String KEY = "inboxExpanded";
    private static final List<String> SECTIONS = List.of("confirm", "upcoming", "expired");

    private InboxReturn() {
    }

    static void remember(HttpSession session, Set<String> expanded) {
        session.setAttribute(KEY, SECTIONS.stream().filter(expanded::contains)
                .map(section -> "all=" + section)
                .collect(Collectors.joining("&")));
    }

    static String url(HttpSession session) {
        String query = (String) session.getAttribute(KEY);
        return "/notifications" + (query == null || query.isEmpty() ? "" : "?" + query) + "#return";
    }
}
