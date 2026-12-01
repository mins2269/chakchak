package com.chakchak.domain;

import java.util.ArrayList;
import java.util.List;

/** 쉼표로 구분해 입력한 태그의 규칙 */
public final class TagNames {

    public static final int MAX_COUNT = 7;
    public static final int MAX_LENGTH = 15;

    private TagNames() {
    }

    /** 공백과 빈 값을 빼고, 대소문자만 다른 중복은 먼저 쓴 것만 남긴다. */
    public static List<String> parse(String input) {
        List<String> names = new ArrayList<>();
        if (input == null) {
            return names;
        }
        for (String part : input.split(",")) {
            String name = part.strip();
            if (name.isEmpty() || names.stream().anyMatch(name::equalsIgnoreCase)) {
                continue;
            }
            if (name.codePointCount(0, name.length()) > MAX_LENGTH) {
                throw new InvalidDraftException("태그는 " + MAX_LENGTH + "자까지 입력할 수 있습니다.");
            }
            names.add(name);
        }
        if (names.size() > MAX_COUNT) {
            throw new InvalidDraftException("태그는 " + MAX_COUNT + "개까지 입력할 수 있습니다.");
        }
        return names;
    }
}
