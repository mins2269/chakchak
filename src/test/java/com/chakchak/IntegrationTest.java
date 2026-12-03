package com.chakchak;

import com.chakchak.analysis.AiCallBudget;
import com.chakchak.analysis.AiClassifier;
import com.chakchak.analysis.AiGateway;
import com.chakchak.analysis.OcrService;
import com.chakchak.push.PushSender;
import com.chakchak.repository.ScreenshotRepository;
import com.chakchak.security.LoginAttemptLimiter;
import com.chakchak.security.LoginUserDetailsService;
import com.chakchak.security.SignupLimiter;
import com.chakchak.service.AnalysisDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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

    /** 분석은 외부 호출 없이 시험한다. OCR·AI·처리 시작은 가짜이고, 필요한 시험이 응답을 정한다. */
    @MockitoBean
    AnalysisDispatcher analysisDispatcher;

    @MockitoBean
    OcrService ocrService;

    @MockitoBean
    AiClassifier aiClassifier;

    /** 외부 푸시 서비스로 보내지 않는다. */
    @MockitoBean
    PushSender pushSender;

    /** 실제처럼 동작하고, 한도 시험에서만 값을 바꾼다. */
    @MockitoSpyBean
    AiGateway aiGateway;

    @MockitoSpyBean
    AiCallBudget aiCallBudget;

    @Autowired
    LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    SignupLimiter signupLimiter;

    /** 시험들이 같은 IP를 쓰므로 시도 횟수 기록을 매번 비운다. */
    @BeforeEach
    void resetAttemptLimits() {
        loginAttemptLimiter.clear();
        signupLimiter.clear();
    }
}
