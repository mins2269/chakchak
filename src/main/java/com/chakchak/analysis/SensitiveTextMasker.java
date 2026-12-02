package com.chakchak.analysis;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI에 보내기 전에 민감한 번호를 가린다. 날짜, 금액, 상품명은 가리지 않는다.
 * 완벽하지 않으므로 동의 문구에도 가리지 못한 정보가 있을 수 있다고 밝힌다.
 * 가린 글자는 저장하지 않고, 보낼 때마다 만든다.
 */
public final class SensitiveTextMasker {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    /** 주민·외국인등록번호 */
    private static final Pattern RESIDENT_ID = Pattern.compile("(?<!\\d)\\d{6}[- ]?[1-8]\\d{6}(?!\\d)");
    /** 카드번호: 4-4-4-4, 4-6-5. 구분자는 하이픈이나 공백 하나이며 줄바꿈은 넘지 않는다. */
    private static final Pattern CARD = Pattern.compile(
            "(?<!\\d)(?:\\d{4}[- ]){3}\\d{4}(?!\\d)|(?<!\\d)\\d{4}[- ]\\d{6}[- ]\\d{5}(?!\\d)");
    private static final Pattern MOBILE = Pattern.compile(
            "(?<!\\d)(?:\\+82[-. ]?1[016789]|01[016789])[-. ]?\\d{3,4}[-. ]?\\d{4}(?!\\d)");
    private static final Pattern LANDLINE = Pattern.compile(
            "(?<!\\d)\\(?0(?:2|[3-6][1-5])\\)?[-. ]?\\d{3,4}[-. ]\\d{4}(?!\\d)");
    /** 1588-1234 같은 대표번호 */
    private static final Pattern REPRESENTATIVE = Pattern.compile("(?<!\\d)1[5-9]\\d{2}[- ]\\d{4}(?!\\d)");
    /** 하이픈으로 나뉜 숫자 묶음. 자릿수와 날짜 여부를 따로 확인한다. */
    private static final Pattern HYPHENATED = Pattern.compile("(?<![\\d-])\\d{2,6}(?:-\\d{2,8}){2,3}(?![\\d-])");
    private static final Pattern DATE_PARTS = Pattern.compile("(\\d{2}|\\d{4})-(\\d{1,2})-(\\d{1,2})");
    /** ABCD-1234-EFGH 같은 쿠폰 코드: 대문자와 숫자가 함께 있다. */
    private static final Pattern COUPON_GROUPS = Pattern.compile(
            "(?<![A-Za-z0-9])(?=[A-Z0-9-]*\\d)(?=[A-Z0-9-]*[A-Z])[A-Z0-9]{3,6}(?:-[A-Z0-9]{3,6}){2,}(?![A-Za-z0-9])");
    private static final Pattern COUPON_TOKEN = Pattern.compile(
            "(?<![A-Za-z0-9])(?=[A-Z0-9]*\\d)(?=[A-Z0-9]*[A-Z])[A-Z0-9]{10,}(?![A-Za-z0-9])");
    /** 1234 5678 9012 같은 4자리 묶음 3개 이상 */
    private static final Pattern SPACED_DIGITS = Pattern.compile("(?<!\\d)\\d{4}(?: \\d{4}){2,}(?!\\d)");
    /** 바코드 등 10자리 이상 연속한 숫자. 8자리 날짜(20261231)는 남는다. */
    private static final Pattern LONG_DIGITS = Pattern.compile("(?<!\\d)\\d{10,}(?!\\d)");

    private SensitiveTextMasker() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String masked = EMAIL.matcher(text).replaceAll("[이메일]");
        masked = RESIDENT_ID.matcher(masked).replaceAll("[주민번호]");
        masked = CARD.matcher(masked).replaceAll("[카드번호]");
        masked = MOBILE.matcher(masked).replaceAll("[전화번호]");
        masked = LANDLINE.matcher(masked).replaceAll("[전화번호]");
        masked = REPRESENTATIVE.matcher(masked).replaceAll("[전화번호]");
        masked = maskAccounts(masked);
        masked = COUPON_GROUPS.matcher(masked).replaceAll("[쿠폰번호]");
        masked = COUPON_TOKEN.matcher(masked).replaceAll("[쿠폰번호]");
        masked = SPACED_DIGITS.matcher(masked).replaceAll("[쿠폰번호]");
        return LONG_DIGITS.matcher(masked).replaceAll("[쿠폰번호]");
    }

    /** 숫자가 10~16자리인 하이픈 묶음을 계좌번호로 본다. 날짜는 8자리이므로 남는다. */
    private static String maskAccounts(String text) {
        Matcher matcher = HYPHENATED.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String found = matcher.group();
            int digits = found.replace("-", "").length();
            boolean account = digits >= 10 && digits <= 16 && !isDate(found);
            matcher.appendReplacement(result, Matcher.quoteReplacement(account ? "[계좌번호]" : found));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static boolean isDate(String text) {
        Matcher matcher = DATE_PARTS.matcher(text);
        if (!matcher.matches()) {
            return false;
        }
        try {
            int year = Integer.parseInt(matcher.group(1));
            LocalDate.of(year < 100 ? 2000 + year : year, Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3)));
            return true;
        } catch (DateTimeException e) {
            return false;
        }
    }
}
