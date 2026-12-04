package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.analysis.AiCallBudget;
import com.chakchak.analysis.AiRateLimiter;
import com.chakchak.analysis.AiClassifier;
import com.chakchak.analysis.FakeAiClassifier;
import com.chakchak.analysis.GeminiAiClassifier;
import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** AI 모델과 호출 한도는 설정 파일에서 바꾼다. */
class AiConfigTests {

    /** 무료 등급으로 호출을 시험한 모델. 설정과 같아야 한다. */
    private static final String TESTED_MODEL = "gemini-3.5-flash-lite";

    /** 실제 앱처럼 '30s' 같은 기간 표기를 바꿀 수 있게 한다. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()));

    @Test
    void 설정_파일의_기본값은_시험한_모델과_정해진_한도다() throws IOException {
        // 시험용 설정이 덮어쓰기 전의 main 설정 파일
        Properties main = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertThat(main.getProperty("app.ai.model")).isEqualTo(TESTED_MODEL);
        assertThat(main.getProperty("app.ai.daily-call-limit")).isEqualTo("300");
        assertThat(main.getProperty("app.ai.per-minute-limit")).isEqualTo("10");
        assertThat(main.getProperty("app.ai.user-daily-limit")).isEqualTo("20");
        assertThat(main.getProperty("app.ai.provider")).isEqualTo("fake");
        assertThat(main.getProperty("app.ai.quota-zone")).isEqualTo("America/Los_Angeles");
        // 키는 설정 파일에 값으로 두지 않고 .env의 GEMINI_API_KEY를 가리킨다.
        assertThat(main.getProperty("app.ai.gemini.api-key")).isEqualTo("${GEMINI_API_KEY:}");
    }

    @Test
    void 한도는_설정_값으로_바뀐다() {
        runner.withBean(AiCallBudget.class).withBean(AiRateLimiter.class)
                .withPropertyValues("app.ai.daily-call-limit=7", "app.ai.per-minute-limit=2")
                .run(context -> {
                    assertThat(context.getBean(AiCallBudget.class).remaining()).isEqualTo(7);
                    assertThat(context.getBean(AiRateLimiter.class).perMinute()).isEqualTo(2);
                });
        runner.withBean(AiCallBudget.class).withBean(AiRateLimiter.class)
                .withPropertyValues("app.ai.daily-call-limit=300", "app.ai.per-minute-limit=10")
                .run(context -> {
                    assertThat(context.getBean(AiCallBudget.class).remaining()).isEqualTo(300);
                    assertThat(context.getBean(AiRateLimiter.class).perMinute()).isEqualTo(10);
                });
    }

    @Test
    void 제공자_설정에_따라_가짜_또는_Gemini를_쓴다() {
        ApplicationContextRunner classifiers = runner
                .withUserConfiguration(FakeAiClassifier.class, GeminiAiClassifier.class)
                .withPropertyValues("app.ai.model=" + TESTED_MODEL, "app.ai.gemini.api-key=test-key",
                        "app.ai.gemini.base-url=http://127.0.0.1:1/v1beta");

        classifiers.withPropertyValues("app.ai.provider=fake").run(context ->
                assertThat(context.getBean(AiClassifier.class)).isInstanceOf(FakeAiClassifier.class));
        classifiers.withPropertyValues("app.ai.provider=gemini").run(context ->
                assertThat(context.getBean(AiClassifier.class)).isInstanceOf(GeminiAiClassifier.class));
        // 설정이 없으면 가짜를 쓴다.
        classifiers.run(context ->
                assertThat(context.getBean(AiClassifier.class)).isInstanceOf(FakeAiClassifier.class));
    }

    @Test
    void Gemini를_쓰는데_키가_없으면_시작하지_않는다() {
        runner.withUserConfiguration(GeminiAiClassifier.class)
                .withPropertyValues("app.ai.provider=gemini", "app.ai.model=" + TESTED_MODEL,
                        "app.ai.gemini.base-url=http://127.0.0.1:1/v1beta", "app.ai.gemini.api-key=")
                .run(context -> assertThat(context).hasFailed());
    }
}
