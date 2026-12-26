package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** 버튼 역할 클래스와 사진 상자의 모양. 화면 파일을 읽어 확인한다. */
class ButtonStyleTests {

    private static final Path RESOURCES = Path.of("src/main/resources");
    /** class와 글자를 가진 button, a */
    private static final Pattern ELEMENT = Pattern.compile("<(button|a)\\b([^<]*?)>\\s*([^<]*?)\\s*</\\1>", Pattern.DOTALL);

    @Test
    void 예전_버튼_모양은_남아_있지_않다() throws IOException {
        for (Path file : templates()) {
            assertThat(Files.readString(file)).as(file.toString())
                    .doesNotContainPattern("[\" ]pill[\" -]").doesNotContain("btn-quiet");
        }
        assertThat(css("components.css")).doesNotContain(".pill").doesNotContain("btn-quiet");
    }

    @Test
    void 삭제는_위험_버튼이고_취소는_글자_버튼이다() throws IOException {
        int deletes = 0;
        int cancels = 0;
        for (Path file : templates()) {
            var matcher = ELEMENT.matcher(Files.readString(file));
            while (matcher.find()) {
                String attributes = matcher.group(2);
                if (matcher.group(3).equals("삭제")) {
                    deletes++;
                    assertThat(attributes).as(file + " 삭제").containsPattern("btn-danger|act-danger|btn-text text-danger");
                }
                if (matcher.group(3).equals("취소") && !attributes.contains("search-cancel")) {
                    cancels++;
                    // 사진을 빼거나 지우는 확인창의 취소는 보조 버튼이다. 선택 모드 상단의 취소는 글자 버튼이다.
                    boolean photoConfirm = List.of("archive-folder.html", "screenshot-detail.html", "screenshot-delete.html")
                            .contains(file.getFileName().toString()) && !attributes.contains("select-cancel");
                    assertThat(attributes).as(file + " 취소").contains(photoConfirm ? "btn-secondary" : "btn-text");
                }
            }
        }
        assertThat(deletes).isGreaterThanOrEqualTo(6);
        assertThat(cancels).isEqualTo(11);
    }

    @Test
    void 사진을_담는_상자에는_배경색이_없다() throws IOException {
        String styles = css("components.css") + css("pages.css");
        for (String selector : List.of(".thumb", ".photo, .detail-photo", ".photo-card", ".review-thumb",
                ".tile-picture", ".photo-grid a", ".expiry-original", ".expiry-original img")) {
            var rule = Pattern.compile("(?m)^" + Pattern.quote(selector) + " \\{([^}]*)}").matcher(styles);
            assertThat(rule.find()).as(selector).isTrue();
            assertThat(rule.group(1)).as(selector).doesNotContain("background");
        }
    }

    @Test
    void 목록의_폴더_이름은_16px_굵게이고_상세는_17px이다() throws IOException {
        assertThat(css("components.css"))
                .contains(".list-folder { font-size: 16px; font-weight: 700; }")
                .contains(".list-date { color: var(--sub); font-size: 12px; font-weight: 400; }");
        assertThat(css("pages.css")).contains(".detail-folder { font-size: 17px; font-weight: 700; }");
        for (String name : List.of("fragments/search.html", "notifications.html", "sort-result.html", "ai-review.html")) {
            assertThat(Files.readString(RESOURCES.resolve("templates/" + name))).as(name).contains("list-folder");
        }
        assertThat(Files.readString(RESOURCES.resolve("templates/sort-result.html")))
                .contains("<p class=\"list-date\"").doesNotContain("<b th:text=\"|촬영일");
    }

    @Test
    void AI_최종_확인의_촬영일은_근거_줄_한_곳에만_있다() throws IOException {
        String review = Files.readString(RESOURCES.resolve("templates/ai-review.html"));
        assertThat(review).doesNotContain("head-title")
                .containsOnlyOnce("<span th:text=\"|촬영일 ${item.takenOn}|\"></span>");
        assertThat(css("pages.css"))
                .contains(".review-meta { font-size: 12px; line-height: 1.5; color: var(--sub); }");
    }

    private static List<Path> templates() throws IOException {
        try (Stream<Path> files = Files.walk(RESOURCES.resolve("templates"))) {
            return files.filter(file -> file.toString().endsWith(".html")).toList();
        }
    }

    private static String css(String name) throws IOException {
        return Files.readString(RESOURCES.resolve("static/css/" + name));
    }
}
