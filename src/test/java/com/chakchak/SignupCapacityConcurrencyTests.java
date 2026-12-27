package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;

import com.chakchak.repository.UserRepository;
import com.chakchak.service.SignupFullException;
import com.chakchak.service.UserService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 실제로 커밋하며 동시에 가입한다. 만든 계정은 이메일이 'cap-'로 시작하며 끝나면 지운다. */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SignupCapacityConcurrencyTests extends IntegrationTest {

    private static final int REQUESTS = 30;

    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
        limit(100000);
        jdbcTemplate.update("delete from category where user_id in (select id from users where email like 'cap-%')");
        jdbcTemplate.update("delete from users where email like 'cap-%'");
    }

    @Test
    void 서른_명이_동시에_가입해도_스무_명만_받는다() throws Exception {
        assertThat(userRepository.count()).isZero();
        limit(20);
        CyclicBarrier start = new CyclicBarrier(REQUESTS);
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        try {
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                String email = "cap-" + i + "@example.com";
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    userService.signUp("sub-" + email, email);
                    return null;
                }));
            }
            int accepted = 0;
            for (Future<Object> result : results) {
                try {
                    result.get(60, TimeUnit.SECONDS);
                    accepted++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(SignupFullException.class);
                }
            }
            assertThat(accepted).isEqualTo(20);
            assertThat(userRepository.count()).isEqualTo(20);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 같은_동의를_동시에_두_번_보내도_계정은_하나다() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return userService.signUp("sub-double", "cap-double@example.com");
                }));
            }
            for (Future<String> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo("cap-double@example.com");
            }
            assertThat(userRepository.count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private void limit(int value) {
        ReflectionTestUtils.setField(AopTestUtils.<UserService>getUltimateTargetObject(userService), "maxUsers", value);
    }
}
