package com.chakchak.dto;

/** AI 모드 격자에서 보여주는 항목의 상태 */
public enum AnalysisItemState {
    /** 아직 분석하지 않았다. */
    NEW(true),
    /** 분석에 실패했고 다시 분석할 수 있다. */
    RETRYABLE(true),
    /** 기존 AI 제안이 있어 AI를 호출하지 않고 바로 최종 확인에 보여준다. */
    HAS_SUGGESTION(true),
    /** 다시 분석할 수 없다. 직접 정리해야 한다. */
    FAILED_FINAL(false),
    UNAVAILABLE(false);

    private final boolean selectable;

    AnalysisItemState(boolean selectable) {
        this.selectable = selectable;
    }

    public boolean isSelectable() {
        return selectable;
    }
}
