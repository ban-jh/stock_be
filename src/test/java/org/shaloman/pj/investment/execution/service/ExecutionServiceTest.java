package org.shaloman.pj.investment.execution.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.investment.execution.mapper.ExecutionMapper;

class ExecutionServiceTest {
    private final ExecutionMapper mapper = mock(ExecutionMapper.class);
    private final ExecutionService service = new ExecutionService(mapper);

    @Test
    void 조회_건수는_1에서_200_사이로_제한한다() {
        service.recent(0);
        service.recent(-5);
        service.recent(5000);
        service.recent(30);
        verify(mapper, times(2)).findRecent(1);
        verify(mapper).findRecent(200);
        verify(mapper).findRecent(30);
    }

    @Test
    void 없는_실행은_404() {
        when(mapper.findById("x")).thenReturn(null);
        assertThatThrownBy(() -> service.byId("x")).isInstanceOf(ResourceNotFoundException.class);
    }
}
