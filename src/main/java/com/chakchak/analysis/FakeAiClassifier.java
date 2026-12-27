package com.chakchak.analysis;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 외부 호출 없이 정해진 규칙으로 응답 JSON을 만드는 가짜 AI. 흐름 시험과 개발용이다.
 * 실제 Gemini와 같은 형식의 응답을 만들어 검증기도 함께 시험한다.
 */
@Component
@ConditionalOnProperty(name = "app.ai.provider", havingValue = "fake", matchIfMissing = true)
public class FakeAiClassifier implements AiClassifier {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern FULL_DATE = Pattern.compile("(20\\d{2})[-./]\\s?(\\d{1,2})[-./]\\s?(\\d{1,2})");
    private static final Pattern KOREAN_DATE = Pattern.compile("(\\d{1,2})월\\s?(\\d{1,2})일");
    private static final Map<String, List<String>> KEYWORDS = new LinkedHashMap<>();

    static {
        KEYWORDS.put("쿠폰", List.of("쿠폰", "할인", "교환권", "유효기간"));
        KEYWORDS.put("일정·신청", List.of("신청", "접수", "일정", "마감"));
        KEYWORDS.put("공부", List.of("공부", "시험", "강의", "수업"));
        KEYWORDS.put("맛집·장소", List.of("맛집", "식당", "카페", "메뉴", "주소"));
    }

    @Override
    public String classify(AiRequest request) {
        String text = request.text() == null ? "" : request.text();
        List<String> lines = text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();

        String category = "해당 없음";
        List<String> tags = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : KEYWORDS.entrySet()) {
            List<String> hits = entry.getValue().stream().filter(text::contains).toList();
            if (!hits.isEmpty() && request.categories().contains(entry.getKey())) {
                if (category.equals("해당 없음")) {
                    category = entry.getKey();
                }
                tags.addAll(hits);
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("category", category);
        response.put("title", lines.isEmpty() ? "" : lines.getFirst());
        response.put("tags", tags.stream().distinct().limit(3).toList());
        response.put("expiryDate", null);
        response.put("evidence", null);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String previous = i == 0 ? null : lines.get(i - 1);
            Optional<LocalDate> date = findDates(line, request.today()).stream()
                    .filter(found -> ExpiryEvidence.supports(line, found, previous))
                    .findFirst();
            if (date.isPresent()) {
                response.put("expiryDate", date.get().toString());
                response.put("evidence", line);
                break;
            }
        }
        return MAPPER.writeValueAsString(response);
    }

    private static List<LocalDate> findDates(String line, LocalDate today) {
        List<LocalDate> dates = new ArrayList<>();
        Matcher full = FULL_DATE.matcher(line);
        while (full.find()) {
            add(dates, Integer.parseInt(full.group(1)), full.group(2), full.group(3));
        }
        Matcher korean = KOREAN_DATE.matcher(line);
        while (korean.find()) {
            add(dates, today.getYear(), korean.group(1), korean.group(2));
        }
        return dates;
    }

    private static void add(List<LocalDate> dates, int year, String month, String day) {
        try {
            dates.add(LocalDate.of(year, Integer.parseInt(month), Integer.parseInt(day)));
        } catch (java.time.DateTimeException e) {
            // 달력에 없는 날짜는 건너뛴다.
        }
    }
}
