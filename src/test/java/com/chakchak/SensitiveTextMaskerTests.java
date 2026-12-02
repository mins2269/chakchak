package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.analysis.SensitiveTextMasker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SensitiveTextMaskerTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            010-1234-5678            | [전화번호]
            01012345678              | [전화번호]
            010 1234 5678            | [전화번호]
            010.1234.5678            | [전화번호]
            011-123-4567             | [전화번호]
            +82 10-1234-5678         | [전화번호]
            02-123-4567              | [전화번호]
            031-1234-5678            | [전화번호]
            (02) 1234-5678           | [전화번호]
            1588-1234                | [전화번호]
            1234-5678-9012-3456      | [카드번호]
            1234 5678 9012 3456      | [카드번호]
            3782-822463-10005        | [카드번호]
            110-123-456789           | [계좌번호]
            1002-123-456789          | [계좌번호]
            123-45-67890-12          | [계좌번호]
            900101-1234567           | [주민번호]
            9001011234567            | [주민번호]
            900101 2345678           | [주민번호]
            name.surname+tag@example.co.kr | [이메일]
            ABCD-1234-EFGH-5678      | [쿠폰번호]
            A1B2C3D4E5F6             | [쿠폰번호]
            1234 5678 9012           | [쿠폰번호]
            12345678901234           | [쿠폰번호]
            """)
    void 민감한_번호는_가린다(String original, String placeholder) {
        String masked = SensitiveTextMasker.mask("앞 문장 " + original + " 뒤 문장");

        assertThat(masked).isEqualTo("앞 문장 " + placeholder + " 뒤 문장");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "유효기간 2026-12-31까지", "2026.12.31", "2026/12/31", "12월 31일까지 사용", "20261231", "26-12-31",
            "2026-12-31 ~ 2027-01-31", "2026-12-31 18:00", "10,000원", "1,234,567원", "아메리카노 2잔 4,500원",
            "카페라떼 (ICE) 5,000원 할인", "주문번호 1234", "12:30 입장", "3월 1일 ~ 3월 15일"})
    void 날짜_금액_상품명은_가리지_않는다(String text) {
        assertThat(SensitiveTextMasker.mask(text)).isEqualTo(text);
    }

    @Test
    void 날짜는_남기고_같은_글의_연락처만_가린다() {
        String masked = SensitiveTextMasker.mask("""
                예약일 2026-12-31 18:00
                연락처 010-1234-5678 / mail@test.com
                메뉴 아메리카노 2잔 9,000원
                쿠폰코드 ABCD-1234-EFGH
                """);

        assertThat(masked).contains("예약일 2026-12-31 18:00", "연락처 [전화번호] / [이메일]",
                "메뉴 아메리카노 2잔 9,000원", "쿠폰코드 [쿠폰번호]");
        assertThat(masked).doesNotContain("010-1234-5678", "mail@test.com", "ABCD-1234-EFGH");
    }

    @Test
    void 여러_번호가_이어져도_모두_가린다() {
        String masked = SensitiveTextMasker.mask("010-1111-2222, 010-3333-4444\n1234-5678-9012-3456");

        assertThat(masked).isEqualTo("[전화번호], [전화번호]\n[카드번호]");
    }

    @Test
    void 가린_글자를_다시_가려도_같다() {
        String once = SensitiveTextMasker.mask("연락처 010-1234-5678 유효기간 2026-12-31 코드 ABCD-1234-EFGH");

        assertThat(SensitiveTextMasker.mask(once)).isEqualTo(once);
    }

    @Test
    void 비어_있으면_빈_문자열이다() {
        assertThat(SensitiveTextMasker.mask(null)).isEmpty();
        assertThat(SensitiveTextMasker.mask("")).isEmpty();
    }
}
