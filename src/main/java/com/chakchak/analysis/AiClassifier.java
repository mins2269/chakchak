package com.chakchak.analysis;

/** 글자를 보고 카테고리, 제목, 태그, 만료일, 근거 문장을 제안한다. 구현을 바꿔 끼울 수 있다. */
public interface AiClassifier {

    /**
     * @return 응답 JSON 원문. 검증은 {@link AiResponseParser}가 한다.
     * @throws AiTransientException 잠시 뒤 다시 시도하면 될 수 있는 오류(503, 429 등)
     * @throws AiException          다시 시도해도 같은 오류
     */
    String classify(AiRequest request);
}
