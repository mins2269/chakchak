package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.analysis.AiRequest;
import com.chakchak.analysis.AiResponseParser;
import com.chakchak.analysis.AiSuggestion;
import com.chakchak.analysis.FakeAiClassifier;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FakeAiClassifierTests {

    private static final List<String> CATEGORIES = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private final FakeAiClassifier classifier = new FakeAiClassifier();

    @Test
    void 가짜_응답도_검증기를_통과하는_JSON이다() {
        String text = "카페 할인 쿠폰\n유효기간 2026-12-31 까지\n아메리카노 1+1";

        AiSuggestion suggestion = suggest(text, CATEGORIES);

        assertThat(suggestion.categoryName()).isEqualTo("쿠폰");
        assertThat(suggestion.title()).isEqualTo("카페 할인 쿠폰");
        assertThat(suggestion.tags()).contains("할인", "쿠폰", "유효기간");
        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(suggestion.evidence()).isEqualTo("유효기간 2026-12-31 까지");
    }

    @Test
    void 연도가_없는_날짜는_오늘의_연도로_본다() {
        AiSuggestion suggestion = suggest("수강 신청 안내\n12월 31일까지 접수", CATEGORIES);

        assertThat(suggestion.categoryName()).isEqualTo("일정·신청");
        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(suggestion.evidence()).isEqualTo("12월 31일까지 접수");
    }

    @Test
    void 개설일은_건너뛰고_유효기간을_만료일로_본다() {
        AiSuggestion suggestion = suggest("할인 쿠폰\n발급일 2026-12-01\n유효기간 2026-12-31", CATEGORIES);

        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(suggest("통장 개설일 2026-12-01", CATEGORIES).expiryDate()).isNull();
    }

    @Test
    void 연도_없는_범위는_끝_날짜를_만료일로_본다() {
        for (String line : List.of("신청기간 12/20~12/31", "접수 12.20~31", "12/20~12/31")) {
            assertThat(suggest(line, CATEGORIES).expiryDate()).as(line).isEqualTo(LocalDate.of(2026, 12, 31));
        }
        assertThat(suggest("결제일 12/20", CATEGORIES).expiryDate()).isNull();
    }

    @Test
    void 맞는_카테고리가_없으면_해당_없음이다() {
        assertThat(suggest("그냥 메모입니다", CATEGORIES).categoryName()).isNull();
        // 사용자가 '쿠폰' 카테고리를 지웠거나 이름을 바꾼 경우
        assertThat(suggest("할인 쿠폰", List.of("공부")).categoryName()).isNull();
    }

    @Test
    void 날짜가_없으면_만료일과_근거가_없다() {
        AiSuggestion suggestion = suggest("맛집 메뉴 안내", CATEGORIES);

        assertThat(suggestion.categoryName()).isEqualTo("맛집·장소");
        assertThat(suggestion.expiryDate()).isNull();
        assertThat(suggestion.evidence()).isNull();
    }

    @Test
    void 잘못된_날짜는_만료일로_쓰지_않는다() {
        assertThat(suggest("쿠폰 2026-13-45 까지", CATEGORIES).expiryDate()).isNull();
    }

    private AiSuggestion suggest(String text, List<String> categories) {
        String raw = classifier.classify(new AiRequest(text, categories, TODAY));
        return AiResponseParser.parse(raw, text, categories);
    }
}
