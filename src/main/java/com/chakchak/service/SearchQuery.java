package com.chakchak.service;

import com.chakchak.dto.TextPart;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;

/** 검색어를 단어로 나누고, 결과에서 일치한 부분을 찾는다. 대소문자는 무시한다. */
final class SearchQuery {

    static final int MIN_LENGTH = 2;
    static final int MAX_LENGTH = 100;
    private static final int MAX_TERMS = 10;
    /** 찾은 글자 앞뒤로 보여주는 글자 수 */
    private static final int CONTEXT = 20;
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");

    private final List<String> terms;

    private SearchQuery(List<String> terms) {
        this.terms = terms;
    }

    /** 앞뒤 공백을 뺀 검색어가 {@link #MIN_LENGTH}자보다 짧으면 단어가 없다. 너무 긴 입력은 앞부분만 쓴다. */
    static SearchQuery of(String input) {
        String text = input == null ? "" : SPACES.matcher(input).replaceAll(" ").strip();
        if (length(text) < MIN_LENGTH) {
            return new SearchQuery(List.of());
        }
        if (length(text) > MAX_LENGTH) {
            text = text.substring(0, text.offsetByCodePoints(0, MAX_LENGTH));
        }
        return new SearchQuery(Arrays.stream(text.split(" "))
                .filter(term -> !term.isEmpty())
                .distinct()
                .limit(MAX_TERMS)
                .toList());
    }

    boolean isEmpty() {
        return terms.isEmpty();
    }

    List<String> terms() {
        return terms;
    }

    /** 전체 글자를 일치한 부분과 아닌 부분으로 나눈다. */
    List<TextPart> highlight(String text) {
        return parts(text, matches(text), 0, text.length());
    }

    /**
     * 후보 글자 중에서 보여줄 부분을 고른다. 제목에 없는 단어가 있는 후보를 먼저, 그다음 아무 단어나 있는 후보를 고른다.
     *
     * @return 처음 일치한 곳과 앞뒤 {@value #CONTEXT}자. 어느 후보에도 없으면 비어 있다.
     */
    List<TextPart> snippet(String title, List<String> candidates) {
        List<String> flattened = candidates.stream()
                .filter(candidate -> candidate != null)
                .map(candidate -> SPACES.matcher(candidate).replaceAll(" ").strip())
                .toList();
        for (String term : terms) {
            if (indexOf(title, term, 0) < 0) {
                for (String text : flattened) {
                    int at = indexOf(text, term, 0);
                    if (at >= 0) {
                        return around(text, at, at + term.length());
                    }
                }
            }
        }
        for (String text : flattened) {
            BitSet found = matches(text);
            if (!found.isEmpty()) {
                int start = found.nextSetBit(0);
                return around(text, start, found.nextClearBit(start));
            }
        }
        return List.of();
    }

    private List<TextPart> around(String text, int start, int end) {
        int before = Math.min(CONTEXT, text.codePointCount(0, start));
        int after = Math.min(CONTEXT, text.codePointCount(end, text.length()));
        int from = text.offsetByCodePoints(start, -before);
        int to = text.offsetByCodePoints(end, after);
        List<TextPart> result = new ArrayList<>();
        if (from > 0) {
            result.add(new TextPart("…", false));
        }
        result.addAll(parts(text, matches(text), from, to));
        if (to < text.length()) {
            result.add(new TextPart("…", false));
        }
        return result;
    }

    private BitSet matches(String text) {
        BitSet found = new BitSet(text.length());
        for (String term : terms) {
            for (int at = indexOf(text, term, 0); at >= 0; at = indexOf(text, term, at + 1)) {
                found.set(at, at + term.length());
            }
        }
        return found;
    }

    private static List<TextPart> parts(String text, BitSet found, int from, int to) {
        List<TextPart> result = new ArrayList<>();
        int start = from;
        while (start < to) {
            boolean match = found.get(start);
            int end = Math.min(to, match ? found.nextClearBit(start) : nextSetOr(found, start, to));
            result.add(new TextPart(text.substring(start, end), match));
            start = end;
        }
        return result;
    }

    private static int nextSetOr(BitSet found, int from, int otherwise) {
        int next = found.nextSetBit(from);
        return next < 0 ? otherwise : next;
    }

    private static int indexOf(String text, String term, int from) {
        for (int i = from; i + term.length() <= text.length(); i++) {
            if (text.regionMatches(true, i, term, 0, term.length())) {
                return i;
            }
        }
        return -1;
    }

    private static int length(String text) {
        return text.codePointCount(0, text.length());
    }
}
