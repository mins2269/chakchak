package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.analysis.AiResponseParser;
import com.chakchak.analysis.AiSuggestion;
import com.chakchak.analysis.InvalidAiResponseException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AiResponseParserTests {

    private static final List<String> CATEGORIES = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");
    private static final String TEXT = "카페 할인 쿠폰\n유효기간 2026-12-31 까지\n아메리카노  1+1";

    @Test
    void 올바른_응답을_제안으로_바꾼다() {
        AiSuggestion suggestion = AiResponseParser.parse("""
                {"category":"쿠폰","title":"카페 할인 쿠폰","tags":["카페","할인"],
                 "expiryDate":"2026-12-31","evidence":"유효기간 2026-12-31 까지","unknown":"무시"}
                """, TEXT, CATEGORIES);

        assertThat(suggestion).isEqualTo(new AiSuggestion("쿠폰", "카페 할인 쿠폰", List.of("카페", "할인"),
                LocalDate.of(2026, 12, 31), "유효기간 2026-12-31 까지"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"개설일 2026.12.01", "발급일: 2026년 12월 1일", "2026.12.01 발급", "결제일 2026-12-01",
            "발급일 2026.12.01 (유효기간 1년)", "유효기간 2026.12.01 ~ 2026.12.31", "2026.12.01"})
    void 개설일_발급일처럼_만료가_아닌_날짜는_제안하지_않는다(String line) {
        AiSuggestion suggestion = AiResponseParser.parse(
                "{\"expiryDate\":\"2026-12-01\",\"evidence\":\"%s\"}".formatted(line), line, CATEGORIES);

        assertThat(suggestion.expiryDate()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"유효기간 2026.12.31", "12월 31일까지", "2026.12.31(목) 23:59까지", "신청 마감 12/31",
            "발급일 2026.12.01 유효기간 2026.12.31", "2026.12.01 ~ 2026.12.31", "결제 기한: 26.12.31", "유효기간\n2026.12.31"})
    void 만료를_뜻하는_날짜는_제안한다(String text) {
        String evidence = text.substring(text.indexOf('\n') + 1);
        AiSuggestion suggestion = AiResponseParser.parse(
                "{\"expiryDate\":\"2026-12-31\",\"evidence\":\"%s\"}".formatted(evidence), text, CATEGORIES);

        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @ParameterizedTest
    @ValueSource(strings = {"사용기한 2026.12.31", "사용 기한: 2026년 12월 31일", "유효기간 2026-12-31", "2026.12.31 만료",
            "만료일 12/31", "접수 마감 12월 31일", "12월 31일까지", "12월 31일(목) 오후 6시까지", "12/31 자정까지",
            "신청기간 12/20~12/31", "접수 기간: 2026.12.20 ~ 2026.12.31", "신청·접수 12.20(일) ~ 12.31(목)",
            "12/20~12/31", "12/20~31", "12월 20일 ~ 31일", "12월 20일부터 12월 31일까지", "유효기간: 발급일 ~ 2026.12.31",
            "결제 기한 2026.12.31", "신청 기간\n12/20~12/31"})
    void 만료를_뜻하는_표현과_범위의_끝_날짜는_제안한다(String text) {
        assertThat(suggested(text, "2026-12-31")).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @ParameterizedTest
    @ValueSource(strings = {"개설일 2026.12.20", "발급일 2026-12-20", "결제일 12/20", "결제일: 2026년 12월 20일",
            "결제 일시 2026.12.20 14:30", "카드 발급 12.20", "개설일\n2026.12.20", "신청기간 12/20~12/31",
            "12/20~31", "12월 20일부터 12월 31일까지"})
    void 개설일_발급일_결제일과_범위의_시작_날짜는_제안하지_않는다(String text) {
        assertThat(suggested(text, "2026-12-20")).isNull();
    }

    /** 근거가 마지막 줄인 응답 */
    private static LocalDate suggested(String text, String date) {
        String evidence = text.substring(text.indexOf('\n') + 1);
        return AiResponseParser.parse("{\"expiryDate\":\"%s\",\"evidence\":\"%s\"}".formatted(date, evidence),
                text, CATEGORIES).expiryDate();
    }

    @Test
    void 코드_블록으로_감싼_응답도_읽는다() {
        AiSuggestion suggestion = AiResponseParser.parse("```json\n{\"category\":\"공부\"}\n```", TEXT, CATEGORIES);

        assertThat(suggestion.categoryName()).isEqualTo("공부");
    }

    @Test
    void 카테고리는_사용자의_목록에_있는_이름만_받는다() {
        assertThat(parse("{\"category\":\" 쿠폰 \"}").categoryName()).isEqualTo("쿠폰");
        assertThat(parse("{\"category\":\"맛집·장소\"}").categoryName()).isEqualTo("맛집·장소");
        assertThat(parse("{\"category\":\"해당 없음\"}").categoryName()).isNull();
        assertThat(parse("{\"category\":\"여행\"}").categoryName()).isNull();
        assertThat(parse("{\"category\":\"\"}").categoryName()).isNull();
        assertThat(parse("{\"category\":3}").categoryName()).isNull();
        assertThat(parse("{}").categoryName()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026/12/31", "2026-13-01", "2026-02-30", "12월 31일", "내일", "", "20261231"})
    void 날짜_형식이_틀리면_날짜만_버린다(String date) {
        AiSuggestion suggestion = parse("""
                {"category":"쿠폰","title":"제목","expiryDate":"%s","evidence":"유효기간 2026-12-31 까지"}
                """.formatted(date));

        assertThat(suggestion.expiryDate()).isNull();
        assertThat(suggestion.categoryName()).isEqualTo("쿠폰");
        assertThat(suggestion.title()).isEqualTo("제목");
    }

    @Test
    void 근거가_없으면_날짜를_버린다() {
        assertThat(parse("{\"expiryDate\":\"2026-12-31\"}").expiryDate()).isNull();
        assertThat(parse("{\"expiryDate\":\"2026-12-31\",\"evidence\":\"  \"}").expiryDate()).isNull();
    }

    @Test
    void 근거_문장이_보낸_글자에_없으면_근거와_날짜를_버린다() {
        AiSuggestion suggestion = parse("""
                {"expiryDate":"2026-12-31","evidence":"올해 12월 31일까지 쓸 수 있어요"}
                """);

        assertThat(suggestion.evidence()).isNull();
        assertThat(suggestion.expiryDate()).isNull();
    }

    @Test
    void 근거에_날짜의_월과_일이_없으면_날짜를_버리고_근거는_남긴다() {
        AiSuggestion suggestion = parse("""
                {"expiryDate":"2026-11-30","evidence":"유효기간 2026-12-31 까지"}
                """);

        assertThat(suggestion.expiryDate()).isNull();
        assertThat(suggestion.evidence()).isEqualTo("유효기간 2026-12-31 까지");
    }

    @Test
    void 공백과_대소문자_차이는_같은_근거로_본다() {
        AiSuggestion suggestion = AiResponseParser.parse("""
                {"expiryDate":"2026-12-31","evidence":"valid  UNTIL 12/31"}
                """, "Coupon\nvalid until\n12/31\nthanks", CATEGORIES);

        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(suggestion.evidence()).isEqualTo("valid  UNTIL 12/31");
    }

    @Test
    void 월일_표기가_달라도_숫자가_있으면_받는다() {
        for (String line : List.of("12월 31일까지", "유효기간 2026.12.31", "26/12/31 마감", "~12/31")) {
            AiSuggestion suggestion = AiResponseParser.parse(
                    "{\"expiryDate\":\"2026-12-31\",\"evidence\":\"" + line + "\"}", line + " 사용", CATEGORIES);

            assertThat(suggestion.expiryDate()).as(line).isEqualTo(LocalDate.of(2026, 12, 31));
        }
    }

    @Test
    void 제목과_태그를_규칙에_맞게_정리한다() {
        String longTitle = "가".repeat(300);
        AiSuggestion suggestion = parse("""
                {"title":"  %s  ","tags":["a","A"," b ","","가나다라마바사아자차카타파하가나","c,d","e","f","g","h",3]}
                """.formatted(longTitle));

        assertThat(suggestion.title()).hasSize(200);
        // 대소문자만 다른 중복, 빈 값, 15자 초과, 숫자는 빼고 쉼표는 공백으로 바꾸며 7개까지 남긴다.
        assertThat(suggestion.tags()).containsExactly("a", "b", "c d", "e", "f", "g", "h");
        assertThat(parse("{\"title\":\"   \"}").title()).isNull();
    }

    @Test
    void 태그를_쉼표로_이은_문자열로_받아도_된다() {
        assertThat(parse("{\"tags\":\"카페, 할인 ,카페\"}").tags()).containsExactly("카페", "할인");
        assertThat(parse("{\"tags\":null}").tags()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not json", "[1,2]", "\"text\"", "{", "{\"category\":", "null", "12"})
    void 쓸_수_없는_응답은_거절하고_내용을_메시지에_담지_않는다(String raw) {
        assertThatThrownBy(() -> AiResponseParser.parse(raw, TEXT, CATEGORIES))
                .isInstanceOf(InvalidAiResponseException.class)
                .satisfies(e -> {
                    if (!raw.isBlank()) {
                        assertThat(e.getMessage()).doesNotContain(raw);
                    }
                });
    }

    @Test
    void 보낸_글자가_없어도_근거_없는_응답은_읽는다() {
        AiSuggestion suggestion = AiResponseParser.parse("{\"category\":\"쿠폰\"}", null, CATEGORIES);

        assertThat(suggestion.categoryName()).isEqualTo("쿠폰");
    }

    private AiSuggestion parse(String raw) {
        return AiResponseParser.parse(raw, TEXT, CATEGORIES);
    }
}
