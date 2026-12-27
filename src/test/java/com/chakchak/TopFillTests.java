package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** 상태바 자리의 단색 영역은 모든 화면이 같은 규칙으로 쓴다. */
class TopFillTests {

    @Test
    void 모든_화면의_본문_맨_앞에_상단_단색_영역을_둔다() throws IOException {
        Resource[] pages = new PathMatchingResourcePatternResolver().getResources("classpath:templates/*.html");

        assertThat(pages).hasSizeGreaterThan(15);
        assertThat(Arrays.stream(pages)).allSatisfy(page -> assertThat(page.getContentAsString(StandardCharsets.UTF_8))
                .containsPattern("<body[^>]*>\\s*<div th:replace=\"~\\{fragments/layout :: topFill\\}\"></div>"));
    }

    @Test
    void theme_color는_화면_배경색과_같다() throws IOException {
        Resource[] pages = new PathMatchingResourcePatternResolver().getResources("classpath:templates/*.html");
        String tokens = new ClassPathResource("static/css/tokens.css").getContentAsString(StandardCharsets.UTF_8);
        // --page-bg가 가리키는 두 색
        assertThat(tokens).contains("--bg: #f5f5f7;", "--surface: #ffffff;");

        assertThat(Arrays.stream(pages)).allSatisfy(page -> {
            String html = page.getContentAsString(StandardCharsets.UTF_8);
            String expected = html.contains("<body class=\"page-gray\">") ? "#f5f5f7" : "#ffffff";
            // 첫 화면은 CSRF 값이 없는 자기 head를, 임시 구글 시험 화면은 자기 manifest를 쓰는 head를 쓴다.
            assertThat(html).containsPattern(java.util.Set.of("landing.html", "google-test.html").contains(page.getFilename())
                    ? "name=\"theme-color\" content=\"" + expected + "\""
                    : "head\\([^)]*, '" + expected + "'\\)");
        });
    }
}
