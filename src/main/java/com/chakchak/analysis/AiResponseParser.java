package com.chakchak.analysis;

import com.chakchak.domain.TagNames;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 응답(JSON)을 검증해 제안으로 바꾼다. AI의 말을 그대로 믿지 않는다.
 * <ul>
 *   <li>JSON이 아니면 쓸 수 없는 응답이다.</li>
 *   <li>카테고리는 사용자의 목록에 있는 이름만 받는다. 아니면 '해당 없음'(null)이다.</li>
 *   <li>날짜 형식이 틀리면 날짜만 버린다.</li>
 *   <li>근거 문장이 보낸 글자에 없으면 근거와 날짜를 버린다. 근거에 월·일 숫자가 없어도 날짜를 버린다.</li>
 *   <li>개설일·발급일처럼 만료를 뜻하지 않는 날짜는 버린다. ({@link ExpiryEvidence})</li>
 * </ul>
 * 오류 메시지에 응답 내용을 담지 않는다.
 */
public final class AiResponseParser {

    public static final int TITLE_MAX_LENGTH = 200;
    public static final int EVIDENCE_MAX_LENGTH = 1000;
    public static final int TAG_MAX_COUNT = 7;
    public static final int TAG_MAX_LENGTH = 15;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private AiResponseParser() {
    }

    /**
     * @param sentText   AI에 실제로 보낸(가린) 글자. 근거 문장이 여기에 있어야 한다.
     * @param categories 사용자의 카테고리 이름
     */
    public static AiSuggestion parse(String raw, String sentText, List<String> categories) {
        JsonNode root = read(raw);
        String category = matchCategory(text(root, "category"), categories);
        String title = truncate(blankToNull(text(root, "title")), TITLE_MAX_LENGTH);
        List<String> tags = tags(root.get("tags"));

        String evidence = truncate(blankToNull(text(root, "evidence")), EVIDENCE_MAX_LENGTH);
        if (evidence != null && !contains(sentText, evidence)) {
            evidence = null;
        }
        LocalDate expiryDate = date(text(root, "expiryDate"));
        if (expiryDate != null && (evidence == null || !mentions(evidence, expiryDate)
                || !ExpiryEvidence.supports(evidence, expiryDate, lineBefore(sentText, evidence)))) {
            expiryDate = null;
        }
        return new AiSuggestion(category, title, tags, expiryDate, evidence);
    }

    private static JsonNode read(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidAiResponseException("응답이 비어 있습니다.");
        }
        try {
            JsonNode root = MAPPER.readTree(stripCodeFence(raw.strip()));
            if (root == null || !root.isObject()) {
                throw new InvalidAiResponseException("응답이 JSON 객체가 아닙니다.");
            }
            return root;
        } catch (JacksonException e) {
            // 예외 메시지에는 응답 일부가 들어갈 수 있어 담지 않는다.
            throw new InvalidAiResponseException("응답을 JSON으로 읽을 수 없습니다.");
        }
    }

    /** ```json ... ``` 로 감싼 응답을 벗긴다. */
    private static String stripCodeFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        int firstLineEnd = text.indexOf('\n');
        int lastFence = text.lastIndexOf("```");
        if (firstLineEnd < 0 || lastFence <= firstLineEnd) {
            return text;
        }
        return text.substring(firstLineEnd + 1, lastFence).strip();
    }

    private static String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node != null && node.isString() ? node.stringValue() : null;
    }

    private static String matchCategory(String name, List<String> categories) {
        String stripped = blankToNull(name);
        if (stripped == null) {
            return null;
        }
        return categories.stream()
                .filter(category -> category.strip().equalsIgnoreCase(stripped))
                .findFirst()
                .orElse(null);
    }

    /** 배열이나 쉼표로 이은 문자열을 받는다. 규칙에 맞지 않는 태그는 버린다. */
    private static List<String> tags(JsonNode node) {
        List<String> candidates = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(item -> {
                if (item.isString()) {
                    // 한 항목 안의 쉼표는 나누지 않고 공백으로 바꾼다.
                    candidates.addAll(TagNames.split(item.stringValue().replace(',', ' ')));
                }
            });
        } else if (node != null && node.isString()) {
            candidates.addAll(TagNames.split(node.stringValue()));
        }
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String candidate : candidates) {
            String tag = candidate.strip();
            if (tag.isEmpty() || tag.codePointCount(0, tag.length()) > TAG_MAX_LENGTH
                    || !seen.add(tag.toLowerCase(Locale.ROOT))) {
                continue;
            }
            result.add(tag);
            if (result.size() == TAG_MAX_COUNT) {
                break;
            }
        }
        return result;
    }

    private static LocalDate date(String value) {
        String stripped = blankToNull(value);
        if (stripped == null) {
            return null;
        }
        try {
            return LocalDate.parse(stripped);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean contains(String text, String evidence) {
        return text != null && normalize(text).contains(normalize(evidence));
    }

    /** 근거 문장 안에 날짜의 월과 일이 숫자로 들어 있는지. 예: 12월 31일, 2026.12.31, 12/31 */
    private static boolean mentions(String evidence, LocalDate date) {
        Set<Integer> numbers = new HashSet<>();
        Matcher matcher = DIGITS.matcher(evidence);
        while (matcher.find()) {
            String digits = matcher.group();
            if (digits.length() <= 4) {
                numbers.add(Integer.parseInt(digits));
            }
        }
        return numbers.contains(date.getMonthValue()) && numbers.contains(date.getDayOfMonth());
    }

    /** 보낸 글자에서 근거 문장이 있는 줄의 윗줄. 근거가 여러 줄에 걸치면 null */
    private static String lineBefore(String text, String evidence) {
        List<String> lines = text.lines().filter(line -> !line.isBlank()).toList();
        String wanted = normalize(evidence);
        for (int i = 1; i < lines.size(); i++) {
            if (normalize(lines.get(i)).contains(wanted)) {
                return lines.get(i - 1);
            }
        }
        return null;
    }

    private static String normalize(String text) {
        return WHITESPACE.matcher(text.strip()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value == null || value.codePointCount(0, value.length()) <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints)).strip();
    }
}
