package com.chakchak.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 태그 입력의 규칙. 쉼표로 나누고, 맨 앞(처음, 공백이나 쉼표 바로 뒤)의 #에서도 나눈다. "C#"의 #는 글자다.
 * 저장하는 이름에는 앞의 #를 넣지 않으며, 개수와 글자 수도 그 이름으로 센다.
 * 화면의 미리 보기(static/js/tags.js)도 같은 규칙이다.
 */
public final class TagNames {

    public static final int MAX_COUNT = 7;
    public static final int MAX_LENGTH = 15;
    private static final Pattern LEADING_HASH = Pattern.compile("(^|[\\s\\p{Z},])#+");

    private TagNames() {
    }

    /** 나눈 이름들. 공백과 빈 값은 빼고, 중복과 제한은 보지 않는다. 앞에 #를 붙여 저장한 이름을 보여줄 때도 쓴다. */
    public static List<String> split(String input) {
        if (input == null) {
            return List.of();
        }
        return Arrays.stream(LEADING_HASH.matcher(input).replaceAll("$1,").split(","))
                .map(String::strip)
                .filter(name -> !name.isEmpty())
                .toList();
    }

    /** 대소문자만 다른 중복은 먼저 쓴 것만 남긴다. */
    public static List<String> parse(String input) {
        List<String> names = new ArrayList<>();
        for (String name : split(input)) {
            if (names.stream().anyMatch(name::equalsIgnoreCase)) {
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
