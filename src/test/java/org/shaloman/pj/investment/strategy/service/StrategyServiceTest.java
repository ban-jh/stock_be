package org.shaloman.pj.investment.strategy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.dto.CreateStrategyVersionRequest;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import tools.jackson.databind.json.JsonMapper;

class StrategyServiceTest {
    private StrategyMapper mapper;
    private StrategyService service;

    @BeforeEach
    void setUp() {
        mapper = mock(StrategyMapper.class);
        service = new StrategyService(mapper, JsonMapper.builder().build());
    }

    private static StrategyVersion version(String mode) {
        StrategyVersion v = new StrategyVersion();
        v.setStrategyCode("CORE");
        v.setVersionNo(2);
        v.setExecutionMode(mode);
        return v;
    }

    @Test
    void 새_버전은_항상_비활성_PAPER로_저장한다() {
        when(mapper.findByCodeAndVersion("CORE", 1)).thenReturn(null, version("PAPER"));
        service.create(new CreateStrategyVersionRequest(" CORE ", 1, " 기본 ", Map.of("risk", Map.of("minimumCashRatio", 0.2))));

        ArgumentCaptor<StrategyVersion> saved = ArgumentCaptor.forClass(StrategyVersion.class);
        verify(mapper).insert(saved.capture());
        assertThat(saved.getValue().getEnabled()).isFalse();
        assertThat(saved.getValue().getExecutionMode()).isEqualTo("PAPER");
        assertThat(saved.getValue().getStrategyCode()).isEqualTo("CORE");
        assertThat(saved.getValue().getStrategyName()).isEqualTo("기본");
        assertThat(saved.getValue().getConfigJson()).contains("\"minimumCashRatio\":0.2");
    }

    @Test
    void 중복_버전은_거부한다() {
        when(mapper.findByCodeAndVersion("CORE", 1)).thenReturn(version("PAPER"));
        assertThatThrownBy(() -> service.create(new CreateStrategyVersionRequest("CORE", 1, "x", Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).insert(any());
    }

    @Test
    void 활성화는_기존_활성_버전을_끄고_지정_버전만_켠다() {
        when(mapper.findByCodeAndVersion("CORE", 2)).thenReturn(version("PAPER"));
        service.activatePaper("CORE", 2);
        var order = inOrder(mapper);
        order.verify(mapper).disableEnabledVersions("CORE");
        order.verify(mapper).enableVersion("CORE", 2);
    }

    @Test
    void LIVE_버전은_활성화하지_않고_기존_활성_버전도_건드리지_않는다() {
        when(mapper.findByCodeAndVersion("CORE", 2)).thenReturn(version("LIVE"));
        assertThatThrownBy(() -> service.activatePaper("CORE", 2)).isInstanceOf(IllegalArgumentException.class);
        verify(mapper, never()).disableEnabledVersions(anyString());
        verify(mapper, never()).enableVersion(anyString(), anyInt());
    }

    @Test
    void 없는_버전_활성화는_404() {
        when(mapper.findByCodeAndVersion("CORE", 9)).thenReturn(null);
        assertThatThrownBy(() -> service.activatePaper("CORE", 9)).isInstanceOf(ResourceNotFoundException.class);
        verify(mapper, never()).disableEnabledVersions(anyString());
    }
}
