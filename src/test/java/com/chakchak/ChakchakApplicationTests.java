package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ChakchakApplicationTests extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void 테스트는_테스트_DB를_사용한다() {
        assertThat(jdbcTemplate.queryForObject("select database()", String.class)).isEqualTo("chakchak_test");
    }

    @Test
    void 컬럼_타입이_ERD와_같다() {
        assertThat(columnType("users", "created_at")).isEqualTo("datetime(6)");
        assertThat(columnType("users", "email")).isEqualTo("varchar(254)");
        assertThat(columnType("persistent_logins", "username")).isEqualTo("varchar(254)");
        assertThat(columnType("persistent_logins", "last_used")).isEqualTo("timestamp");
        assertThat(columnType("screenshot", "status")).isEqualTo("varchar(20)");
        assertThat(columnType("screenshot", "expiry_status")).isEqualTo("varchar(20)");
        assertThat(columnType("screenshot", "extracted_text")).isEqualTo("text");
        assertThat(columnType("screenshot", "taken_on")).isEqualTo("date");
        assertThat(columnType("screenshot", "uploaded_at")).isEqualTo("datetime(6)");
    }

    private String columnType(String table, String column) {
        return jdbcTemplate.queryForObject("""
                select column_type from information_schema.columns
                where table_schema = database() and table_name = ? and column_name = ?
                """, String.class, table, column);
    }

}
