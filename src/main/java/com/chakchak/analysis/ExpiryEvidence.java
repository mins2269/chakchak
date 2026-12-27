package com.chakchak.analysis;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * 날짜가 만료일인지 주변 글자로 판단한다. 개설일·발급일 같은 날짜를 만료일로 제안하지 않게 한다.
 * 만료를 뜻하는 말이 없으면 만료일로 보지 않는다. 제안하지 않은 날짜는 '확인 필요'에서 직접 넣는다.
 */
final class ExpiryEvidence {

    /** 2026.12.31, 26/12/31, 2026년 12월 31일, 12월 31일, 12/31. 묶음은 연도(없을 수 있음), 월, 일 */
    private static final Pattern DATE = Pattern.compile(
            "(?<!\\d)(?:(\\d{4}|\\d{2})\\s?[-./년]\\s?)?(\\d{1,2})\\s?[-./월]\\s?(\\d{1,2})(?!\\d)일?\\.?");
    /** 끝에 일만 적은 범위. 예: 12/20~31, 12월 20일 ~ 31일. 끝 날짜에 월을 채운다. */
    private static final Pattern DAY_ONLY_END = Pattern.compile(
            "(?<!\\d)(\\d{1,2})(\\s?[./월]\\s?)(\\d{1,2})(일?\\.?(?:\\([^)]{1,3}\\))?\\s?[~∼～]\\s?)(\\d{1,2})(?!\\d|\\s?[./월:시\\-])");
    private static final Pattern EXPIRY = Pattern.compile("유효|만료|마감|기한|기간|까지|사용\\s?가능|(?i:valid|until|exp)");
    private static final Pattern ISSUE = Pattern.compile("개설|발급|발행|등록|작성|생성|가입|구매|주문|결제|거래|(?i:issued)");
    /** 날짜 바로 뒤(요일, 시각 다음)의 말 */
    private static final String TAIL = "^\\s*(?:\\([^)]{1,3}\\)\\s*)?(?:(?:오전|오후|밤|낮)\\s*)?"
            + "(?:(?:\\d{1,2}\\s?[:시]\\s?\\d{0,2}분?|자정|정오)\\s*)?";
    private static final Pattern UNTIL_AFTER = Pattern.compile(TAIL + "(?:까지|만료|마감|이내)");
    private static final Pattern START_AFTER = Pattern.compile(TAIL + "(?:부터|[~∼～\\-]|발급|개설|발행|등록|작성)");
    private static final Pattern RANGE_BEFORE = Pattern.compile("[~∼～\\-]\\s*$");

    private ExpiryEvidence() {
    }

    /**
     * @param evidence 날짜가 든 문장
     * @param previous 그 윗줄. 이름표와 날짜가 다른 줄에 있을 때 본다. 날짜가 있는 줄은 쓰지 않는다. 없으면 null
     */
    static boolean supports(String evidence, LocalDate date, String previous) {
        String head = previous == null || DATE.matcher(previous).find() ? "" : previous + "\n";
        String text = expandRange(head + evidence);
        MonthDay wanted = MonthDay.from(date);
        List<MatchResult> found = new ArrayList<>(DATE.matcher(text).results().toList());
        for (int i = 0; i < found.size(); i++) {
            MatchResult match = found.get(i);
            if (!wanted.equals(monthDay(match))) {
                continue;
            }
            String before = text.substring(i == 0 ? 0 : found.get(i - 1).end(), match.start());
            String after = text.substring(match.end(), i + 1 < found.size() ? found.get(i + 1).start() : text.length());
            if (UNTIL_AFTER.matcher(after).find()) {
                return true;
            }
            if (START_AFTER.matcher(after).find()) {
                continue;
            }
            if (RANGE_BEFORE.matcher(before).find() || last(EXPIRY, before) > last(ISSUE, before)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 줄에서 만료일로 볼 수 있는 첫 날짜. 연도가 없으면 오늘의 연도다.
     *
     * @param previous 그 윗줄. 없으면 null
     */
    static Optional<LocalDate> find(String line, LocalDate today, String previous) {
        return DATE.matcher(expandRange(line)).results()
                .map(match -> date(match, today))
                .filter(date -> date != null && supports(line, date, previous))
                .findFirst();
    }

    private static String expandRange(String text) {
        return DAY_ONLY_END.matcher(text).replaceAll("$1$2$3$4$1/$5");
    }

    private static LocalDate date(MatchResult match, LocalDate today) {
        MonthDay day = monthDay(match);
        if (day == null) {
            return null;
        }
        int year = match.group(1) == null ? today.getYear() : Integer.parseInt(match.group(1));
        year = year < 100 ? 2000 + year : year;
        return day.isValidYear(year) ? day.atYear(year) : null;
    }

    private static MonthDay monthDay(MatchResult match) {
        try {
            return MonthDay.of(Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static int last(Pattern pattern, String text) {
        return pattern.matcher(text).results().mapToInt(MatchResult::start).max().orElse(-1);
    }
}
