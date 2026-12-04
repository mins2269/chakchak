package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.TagNames;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** 태그 입력의 분리 규칙. 화면의 tags.js도 같은 규칙이다. */
class TagNamesTests {

    @Test
    void 쉼표로_적어도_되고_맨_앞의_샵으로_적어도_된다() {
        assertThat(TagNames.parse("일정, 정리")).containsExactly("일정", "정리");
        assertThat(TagNames.parse("#일정 #정리")).containsExactly("일정", "정리");
        assertThat(TagNames.parse("#일정,#정리, 여행 #할인")).containsExactly("일정", "정리", "여행", "할인");
        assertThat(TagNames.parse("서울 여행 #맛집")).containsExactly("서울 여행", "맛집");
        assertThat(TagNames.parse("##일정\u3000#정리")).containsExactly("일정", "정리");
    }

    @Test
    void 글자_뒤의_샵은_그대로_둔다() {
        assertThat(TagNames.parse("C#, F#")).containsExactly("C#", "F#");
        assertThat(TagNames.parse("#C# #기초")).containsExactly("C#", "기초");
        assertThat(TagNames.parse("번호#1")).containsExactly("번호#1");
    }

    @Test
    void 샵을_뺀_이름으로_중복을_합친다() {
        assertThat(TagNames.parse("#여행, 여행 ,  #여행")).containsExactly("여행");
        assertThat(TagNames.parse("#Coupon coupon, #COUPON")).containsExactly("Coupon coupon", "COUPON");
        assertThat(TagNames.parse("#Coupon #coupon")).containsExactly("Coupon");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"#", "###", "# # #", "#, #", "  ,  "})
    void 샵과_쉼표만_있으면_태그가_없다(String input) {
        assertThat(TagNames.parse(input)).isEmpty();
    }

    @Test
    void 개수와_글자_수는_샵을_뺀_이름으로_센다() {
        assertThat(TagNames.parse("#" + "가".repeat(15))).containsExactly("가".repeat(15));
        assertThatThrownBy(() -> TagNames.parse("#" + "가".repeat(16)))
                .isInstanceOf(InvalidDraftException.class).hasMessageContaining("15자");
        assertThat(TagNames.parse("#a #b #c #d #e #f #g #a")).hasSize(7);
        assertThatThrownBy(() -> TagNames.parse("#a #b #c #d #e #f #g #h"))
                .isInstanceOf(InvalidDraftException.class).hasMessageContaining("7개");
    }
}
