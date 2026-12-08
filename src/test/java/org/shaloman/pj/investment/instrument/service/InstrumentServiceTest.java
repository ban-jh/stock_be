package org.shaloman.pj.investment.instrument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.investment.instrument.domain.Instrument;
import org.shaloman.pj.investment.instrument.dto.CreateInstrumentRequest;
import org.shaloman.pj.investment.instrument.dto.UpdateInstrumentStateRequest;
import org.shaloman.pj.investment.instrument.mapper.InstrumentMapper;

class InstrumentServiceTest {
    private InstrumentMapper mapper;
    private InstrumentService service;

    @BeforeEach
    void setUp() {
        mapper = mock(InstrumentMapper.class);
        service = new InstrumentService(mapper);
    }

    @Test
    void 등록시_심볼을_정규화하고_기본상태는_WATCH() {
        // MyBatis useGeneratedKeys처럼 insert 시 ID를 채웁니다.
        doAnswer(inv -> { inv.<Instrument>getArgument(0).setInstrumentId(1L); return 1; }).when(mapper).insert(any());
        when(mapper.findById(anyLong())).thenReturn(new Instrument());
        service.create(new CreateInstrumentRequest("US", "ETF", " spy ", " SPDR ", null, null));

        ArgumentCaptor<Instrument> saved = ArgumentCaptor.forClass(Instrument.class);
        verify(mapper).insert(saved.capture());
        assertThat(saved.getValue().getSymbol()).isEqualTo("SPY");
        assertThat(saved.getValue().getDisplayName()).isEqualTo("SPDR");
        assertThat(saved.getValue().getWatchState()).isEqualTo("WATCH");
        assertThat(saved.getValue().getEnabled()).isTrue();
    }

    @Test
    void 잘못된_필터값은_거부한다() {
        assertThatThrownBy(() -> service.findAll("JP", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.findAll(null, "BUY")).isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).findAll(any(), any());
    }

    @Test
    void 없는_종목_상태변경은_404() {
        when(mapper.findById(7L)).thenReturn(null);
        assertThatThrownBy(() -> service.updateState(7L, new UpdateInstrumentStateRequest("ALLOW", true)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(mapper, never()).updateState(any());
    }
}
