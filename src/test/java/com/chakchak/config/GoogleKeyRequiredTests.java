package com.chakchak.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class GoogleKeyRequiredTests {

    @Test
    void 구글_키가_비어_있으면_앱이_시작하지_않는다() {
        assertThatThrownBy(() -> new SecurityConfig().clientRegistrationRepository("", "secret"))
                .hasMessageContaining("GOOGLE_CLIENT_ID");
        assertThatThrownBy(() -> new SecurityConfig().clientRegistrationRepository("id", ""))
                .hasMessageContaining("GOOGLE_CLIENT_SECRET");
    }
}
