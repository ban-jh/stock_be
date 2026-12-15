package org.shaloman.pj.trading.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.investment.execution.domain.ExecutionRecord;
import org.shaloman.pj.investment.execution.mapper.ExecutionMapper;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.marketdata.service.EngineDataLoader;
import org.shaloman.pj.risk.ExecutionGuard;
import org.shaloman.pj.risk.GuardResult;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.shaloman.pj.trading.mapper.TradingMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class PaperRunServiceTest {
    private ExecutionMapper executions;
    private TradingMapper trading;
    private ExecutionGuard guard;
    private PaperRunService service;

    @BeforeEach
    void setUp() {
        executions = mock(ExecutionMapper.class);
        trading = mock(TradingMapper.class);
        guard = mock(ExecutionGuard.class);
        service = new PaperRunService(executions, trading, mock(StrategyMapper.class), mock(EngineDataLoader.class), guard,
                mock(MarketCalendar.class), mock(SettingService.class), mock(JdbcTemplate.class), mock(TransactionTemplate.class),
                JsonMapper.builder().build());
        when(executions.findById(anyString())).thenAnswer(i -> record(i.getArgument(0), "X"));
    }

    private static ExecutionRecord record(String id, String status) {
        ExecutionRecord r = new ExecutionRecord();
        r.setExecutionId(id);
        r.setStatus(status);
        return r;
    }

    @Test
    void sameKeyReturnsFirstResultWithoutRunningAgain() {
        when(executions.findByKey("k")).thenReturn(record("first", "COMPLETED"));
        assertThat(service.run("MANUAL", "k").getExecutionId()).isEqualTo("first");
        verify(executions, never()).insert(anyString(), anyString(), anyString());
        verifyNoInteractions(guard);
    }

    @Test
    void killSwitchStopsAndRecordsReason() {
        when(guard.check()).thenReturn(new GuardResult(true, false, List.of("전체 중지 켜짐: 점검")));
        service.run("MANUAL", "k2");
        verify(executions).finish(anyString(), eq("STOPPED"), isNull(), isNull(), eq("전체 중지 켜짐: 점검"), contains("전체 중지"));
        verifyNoInteractions(trading);
    }

    @Test
    void noOpenPlanStopsWithReason() {
        when(guard.check()).thenReturn(new GuardResult(false, false, List.of()));
        service.run("SCHEDULED", "k3");
        verify(executions).finish(anyString(), eq("STOPPED"), isNull(), isNull(), contains("운용 계획이 없습니다"), anyString());
    }

    @Test
    void concurrentRunIsRejected() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        when(executions.findByKey("slow")).thenAnswer(i -> { inside.countDown(); release.await(5, TimeUnit.SECONDS); return record("s", "COMPLETED"); });
        Thread t = new Thread(() -> service.run("SCHEDULED", "slow"));
        t.start();
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(service.running()).isTrue();
        assertThatThrownBy(() -> service.run("MANUAL", "other")).isInstanceOf(ConflictException.class);
        release.countDown();
        t.join(5000);
        assertThat(service.running()).isFalse();
    }
}
