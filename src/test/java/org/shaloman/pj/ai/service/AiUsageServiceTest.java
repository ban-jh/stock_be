package org.shaloman.pj.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.shaloman.pj.ai.domain.AiUsageDaily;
import org.shaloman.pj.ai.dto.RecordAiUsageRequest;
import org.shaloman.pj.ai.mapper.AiUsageMapper;

class AiUsageServiceTest {
    private final AiUsageMapper mapper = mock(AiUsageMapper.class);
    private final AiUsageService service = new AiUsageService(mapper);
    private final LocalDate day = LocalDate.of(2026, 1, 1);

    @Test
    void 기간은_시작이_끝보다_늦거나_1년을_넘으면_거부() {
        assertThatThrownBy(() -> service.findRange(day, day.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.findRange(day, day.plusYears(1).plusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.findRange(null, day)).isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).findRange(any(), any());
    }

    @Test
    void 정확히_1년은_허용() {
        service.findRange(day, day.plusYears(1));
        verify(mapper).findRange(day, day.plusYears(1));
    }

    @Test
    void 사용량_기록은_제공자코드를_정리해_누적한다() {
        service.record(new RecordAiUsageRequest(day, " OPENAI ", 1, 100, 20, new BigDecimal("0.01")));
        ArgumentCaptor<AiUsageDaily> row = ArgumentCaptor.forClass(AiUsageDaily.class);
        verify(mapper).addUsage(row.capture());
        assertThat(row.getValue().getProviderCode()).isEqualTo("OPENAI");
        assertThat(row.getValue().getCallCount()).isEqualTo(1L);
    }
}
