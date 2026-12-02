package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.analysis.AiRequest;
import com.chakchak.analysis.AiResponseParser;
import com.chakchak.analysis.AiSuggestion;
import com.chakchak.analysis.GeminiAiClassifier;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/**
 * 실제 Gemini를 부르는 시험. 평소에는 실행하지 않고, GEMINI_LIVE=1 이고 GEMINI_API_KEY 환경 변수가 있을 때만 한다.
 * 무료 등급 호출을 한 번 쓰며, 개인정보가 없는 직접 만든 글자만 보낸다. 키는 출력하지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "GEMINI_LIVE", matches = "1")
class GeminiLiveTests {

    private static final List<String> CATEGORIES = List.of("쿠폰", "일정·신청", "공부", "맛집·장소");
    /** 직접 만든 예시 글자. 실제 사람이나 매장의 정보가 아니다. */
    private static final String SAMPLE = """
            카페 모카 1+1 쿠폰
            유효기간 2026년 12월 31일까지
            전 매장에서 사용 가능합니다
            아메리카노 2잔 4,500원
            문의 [전화번호]
            """;

    @Test
    void 개인정보_없는_예시_글자로_실제_호출한_응답이_검증을_통과한다() throws IOException {
        Properties main = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
        GeminiAiClassifier classifier = new GeminiAiClassifier(main.getProperty("app.ai.model"),
                System.getenv("GEMINI_API_KEY"), main.getProperty("app.ai.gemini.base-url"), Duration.ofSeconds(30));
        AiRequest request = new AiRequest(SAMPLE, CATEGORIES, LocalDate.of(2026, 12, 3));

        String raw = classifier.classify(request);
        AiSuggestion suggestion = AiResponseParser.parse(raw, SAMPLE, CATEGORIES);

        // 예시 글자이므로 결과를 보고서에 남긴다.
        System.out.println("LIVE-RESULT " + suggestion);
        System.out.println("LIVE-RAW " + raw.replace("\n", " "));
        assertThat(suggestion.categoryName()).isEqualTo("쿠폰");
        assertThat(suggestion.expiryDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(suggestion.evidence()).contains("12월 31일");
    }
}
