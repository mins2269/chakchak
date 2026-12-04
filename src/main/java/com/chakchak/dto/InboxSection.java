package com.chakchak.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 알림 탭의 한 구역.
 *
 * @param items   보여줄 항목. 펼치지 않았으면 앞의 몇 개
 * @param total   전체 수
 * @param all     펼쳤는지
 * @param toggled 이 구역을 펼치거나 접었을 때 펼쳐져 있을 구역들. 다른 구역의 상태는 유지한다.
 */
public record InboxSection<T>(List<T> items, int total, boolean all, List<String> toggled) {

    public static final int PREVIEW = 3;

    public static <T> InboxSection<T> of(String key, List<T> found, Set<String> expanded) {
        boolean all = expanded.contains(key);
        List<String> toggled = new ArrayList<>(expanded.stream().sorted().toList());
        if (all) {
            toggled.remove(key);
        } else {
            toggled.add(key);
        }
        return new InboxSection<>(all ? found : found.stream().limit(PREVIEW).toList(), found.size(), all, toggled);
    }

    /** '전체 보기'나 접기가 필요한지 */
    public boolean foldable() {
        return total > PREVIEW;
    }
}
