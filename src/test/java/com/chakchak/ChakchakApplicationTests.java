package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc
class ChakchakApplicationTests {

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
    }

    private String columnType(String table, String column) {
        return jdbcTemplate.queryForObject("""
                select column_type from information_schema.columns
                where table_schema = database() and table_name = ? and column_name = ?
                """, String.class, table, column);
    }

}
