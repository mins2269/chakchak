package com.chakchak.analysis;

/** 오늘 AI 호출 한도를 다 썼다. */
public class AiBudgetExceededException extends AiException {

    public AiBudgetExceededException() {
        super("오늘 AI 호출 한도를 다 썼습니다.");
    }
}
