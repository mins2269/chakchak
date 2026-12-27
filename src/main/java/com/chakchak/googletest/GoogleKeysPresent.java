package com.chakchak.googletest;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/** 구글 키 두 개가 모두 있을 때만 시험 화면을 켠다. */
class GoogleKeysPresent implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return StringUtils.hasText(context.getEnvironment().getProperty("app.google.client-id"))
                && StringUtils.hasText(context.getEnvironment().getProperty("app.google.client-secret"));
    }
}
