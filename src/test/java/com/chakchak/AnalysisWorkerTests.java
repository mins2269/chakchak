package com.chakchak;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import com.chakchak.dto.AnalysisTask;
import com.chakchak.service.AnalysisProcessService;
import com.chakchak.service.AnalysisWorker;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class AnalysisWorkerTests {

    @Test
    void 받은_순서대로_하나씩_처리하고_한_장이_실패해도_계속한다() {
        AnalysisProcessService processService = mock(AnalysisProcessService.class);
        doThrow(new IllegalStateException("예상 밖 오류")).when(processService).process(eq(2L), any());
        AnalysisWorker worker = new AnalysisWorker(processService);

        worker.dispatch(List.of(new AnalysisTask(1L, "a"), new AnalysisTask(2L, "b"), new AnalysisTask(3L, "c")));

        InOrder order = inOrder(processService);
        order.verify(processService).process(1L, "a");
        order.verify(processService).process(2L, "b");
        order.verify(processService).process(3L, "c");
        order.verifyNoMoreInteractions();
    }
}
