package org.shaloman.pj.trading.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.engine.EngineFixtures;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.mapper.TradingMapper;
import tools.jackson.databind.json.JsonMapper;

class PlanServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
    private TradingMapper mapper;
    private StrategyMapper strategies;
    private MarketCalendar calendar;
    private SettingService settings;
    private PlanService service;

    @BeforeEach
    void setUp() {
        mapper = mock(TradingMapper.class);
        strategies = mock(StrategyMapper.class);
        calendar = mock(MarketCalendar.class);
        settings = mock(SettingService.class);
        service = new PlanService(mapper, strategies, calendar, settings, JsonMapper.builder().build());
        when(calendar.today()).thenReturn(TODAY);
        when(calendar.isTradingDay(any())).thenReturn(true);
        when(settings.amount(SettingService.PLAN_MIN)).thenReturn(new BigDecimal("100000"));
        when(settings.amount(SettingService.PLAN_MAX)).thenReturn(new BigDecimal("1000000"));
        StrategyVersion v = new StrategyVersion();
        v.setStrategyCode("S");
        v.setVersionNo(1);
        v.setEnabled(true);
        v.setExecutionMode("PAPER");
        v.setConfigJson(EngineFixtures.configJson("{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 5, 7, 3, 0.5, 0, 0));
        when(strategies.findByCodeAndVersion("S", 1)).thenReturn(v);
        when(mapper.findPlan(anyLong())).thenReturn(new InvestmentPlan());
        when(mapper.insertPlan(any())).thenAnswer(i -> { ((InvestmentPlan) i.getArgument(0)).planId = 1L; return 1; });
    }

    private static PlanService.CreatePlanRequest req(String mode, LocalDate start, String amount) {
        return new PlanService.CreatePlanRequest("k1", mode, "S", 1, start, null, new BigDecimal(amount), null);
    }

    @Test
    void createsPlanAndPaperStateWithInvestmentAsCash() {
        service.create(req("PAPER", TODAY.plusDays(1), "500000"));
        verify(mapper).insertPlan(any());
        verify(mapper).insertState(argThat(s -> s.cash.compareTo(new BigDecimal("500000")) == 0 && "[]".equals(s.pendingJson)));
    }

    @Test
    void rejectsLiveMode() {
        assertThatThrownBy(() -> service.create(req("LIVE", TODAY.plusDays(1), "500000"))).hasMessageContaining("LIVE");
        verify(mapper, never()).insertPlan(any());
    }

    @Test
    void rejectsPastDateAndHoliday() {
        assertThatThrownBy(() -> service.create(req("PAPER", TODAY.minusDays(1), "500000"))).hasMessageContaining("오늘 이후");
        when(calendar.isTradingDay(TODAY.plusDays(2))).thenReturn(false);
        assertThatThrownBy(() -> service.create(req("PAPER", TODAY.plusDays(2), "500000"))).hasMessageContaining("휴장일");
    }

    @Test
    void requiresUserDefinedAmountLimits() {
        when(settings.amount(SettingService.PLAN_MAX)).thenReturn(null);
        assertThatThrownBy(() -> service.create(req("PAPER", TODAY.plusDays(1), "500000"))).hasMessageContaining("한도가 정해지지");
    }

    @Test
    void rejectsAmountOutsideLimits() {
        assertThatThrownBy(() -> service.create(req("PAPER", TODAY.plusDays(1), "2000000"))).hasMessageContaining("이하여야");
    }

    @Test
    void onlyOneOpenPlanPerMode() {
        when(mapper.lockOpenPlan("PAPER")).thenReturn(new InvestmentPlan());
        assertThatThrownBy(() -> service.create(req("PAPER", TODAY.plusDays(1), "500000"))).isInstanceOf(ConflictException.class);
    }

    @Test
    void sameIdempotencyKeyReturnsExistingPlan() {
        InvestmentPlan existing = new InvestmentPlan();
        existing.planId = 7L;
        when(mapper.findPlanByKey("k1")).thenReturn(existing);
        assertThat(service.create(req("PAPER", TODAY.plusDays(1), "500000")).planId).isEqualTo(7L);
        verify(mapper, never()).insertPlan(any());
    }
}
