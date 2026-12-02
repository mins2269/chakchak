package com.chakchak.service;

import com.chakchak.dto.AnalysisTask;
import java.util.List;

/** 분석할 항목을 처리 쪽으로 넘긴다. 트랜잭션이 커밋된 뒤에 호출한다. */
public interface AnalysisDispatcher {

    void dispatch(List<AnalysisTask> tasks);
}
