package com.chakchak;

import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.security.LoginUserDetailsService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * 통합 테스트의 공통 설정. 모든 테스트가 컨텍스트 하나를 함께 써야 create-drop이 한 번만 실행된다.
 * spy는 실패 상황을 만들 때만 동작을 바꾸며, 테스트마다 초기화된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
abstract class IntegrationTest {

    @MockitoSpyBean
    LoginUserDetailsService userDetailsService;

    @MockitoSpyBean
    SecurityContextRepository securityContextRepository;

    @MockitoSpyBean
    ScreenshotRepository screenshotRepository;
}
