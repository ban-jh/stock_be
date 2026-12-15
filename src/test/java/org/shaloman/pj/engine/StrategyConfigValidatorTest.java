package org.shaloman.pj.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class StrategyConfigValidatorTest {
    @Test
    void acceptsCompleteMomentumConfig() {
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(
                "{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 5, 7, 3, 0.5, 0.0005, 10));
        assertThat(c.entry().type()).isEqualTo(StrategyConfig.EntryType.MOMENTUM);
        assertThat(c.entry().lookbackDays()).isEqualTo(3);
        assertThat(c.warmupDays()).isGreaterThanOrEqualTo(4);
    }

    @Test
    void reportsEveryMissingOrOutOfRangeKey() {
        assertThatThrownBy(() -> EngineFixtures.config("""
                {"schemaVersion":1,"market":"US","rebalanceEveryTradingDays":0,
                 "universe":{},"entry":{"type":"BREAKOUT"},"exit":{"holdTradingDays":5,"stopLossPct":7},
                 "sizing":{"type":"INVERSE_VOLATILITY","maxPositions":3,"maxPositionWeight":0.5,"minimumCashRatio":1},
                 "costs":{"commissionRate":0,"sellTaxRateKospi":0,"sellTaxRateKosdaq":0,"slippageBps":0}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("market")
                .hasMessageContaining("rebalanceEveryTradingDays")
                .hasMessageContaining("universe.liquidityLookbackDays")
                .hasMessageContaining("entry.breakoutDays")
                .hasMessageContaining("sizing.minimumCashRatio");
    }

    /** 이미 저장된 버전에는 trailingStopPct가 없으므로 0(사용 안 함)으로 읽고, 값이 있으면 범위를 검사합니다. */
    @Test
    void trailingStopIsOptionalButRangeChecked() {
        String json = EngineFixtures.configJson("{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 5, 7, 3, 0.5, 0, 0);
        assertThat(EngineFixtures.config(json).exit().trailingStopPct()).isZero();
        String on = json.replace("\"stopLossPct\":7.0", "\"stopLossPct\":7.0,\"trailingStopPct\":10");
        assertThat(EngineFixtures.config(on).exit().trailingStopPct()).isEqualTo(10);
        assertThatThrownBy(() -> EngineFixtures.config(on.replace(":10", ":100")))
                .hasMessageContaining("exit.trailingStopPct");
    }

    /** trend가 없는 기존 버전은 조건 없음, 있으면 두 값을 모두 검사하고 준비 구간도 늘어납니다. */
    @Test
    void trendIsOptionalButRangeChecked() {
        String json = EngineFixtures.configJson("{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 5, 7, 3, 0.5, 0, 0);
        assertThat(EngineFixtures.config(json).trend()).isEqualTo(StrategyConfig.Trend.NONE);
        StrategyConfig on = EngineFixtures.config(withTrend(json, 60, 0));
        assertThat(on.trend().marketMaDays()).isEqualTo(60);
        assertThat(on.warmupDays()).isGreaterThanOrEqualTo(60);
        assertThatThrownBy(() -> EngineFixtures.config(withTrend(json, 60, 251))).hasMessageContaining("trend.symbolMaDays");
    }

    private static String withTrend(String json, int market, int symbol) {
        return json.replace("\"entry\":", "\"trend\":{\"marketMaDays\":" + market + ",\"symbolMaDays\":" + symbol + "},\"entry\":");
    }

    /** 기간 제한 없이 손절도 목표 수익도 없으면 팔 방법이 없으므로 거부하고, 목표 수익이 있으면 허용합니다. */
    @Test
    void unlimitedHoldingNeedsAnotherExit() {
        String json = EngineFixtures.configJson("{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 0, 0, 3, 0.5, 0, 0);
        assertThatThrownBy(() -> EngineFixtures.config(json)).hasMessageContaining("takeProfitPct");
        StrategyConfig c = EngineFixtures.config(json.replace("\"stopLossPct\":0.0", "\"stopLossPct\":0.0,\"takeProfitPct\":5"));
        assertThat(c.exit().takeProfitPct()).isEqualTo(5);
        assertThat(c.universe().maxPriceKrw()).isZero();
    }

    /** 거래소는 정해진 값만 받고, 순위 교체를 켜면 다른 매도 규칙 없이도 허용합니다. */
    @Test
    void rankRotationSettings() {
        String json = EngineFixtures.configJson("{\"type\":\"LIQUIDITY_RANK\"}", 63, 0, 0, 5, 0.2, 0, 0)
                .replace("\"stopLossPct\":0.0", "\"stopLossPct\":0.0,\"sellWhenOutOfRank\":true");
        assertThat(EngineFixtures.config(json).exit().sellWhenOutOfRank()).isTrue();
        assertThat(EngineFixtures.config(json).universe().exchange()).isEmpty();
        assertThatThrownBy(() -> EngineFixtures.config(json.replace("\"universe\":{", "\"universe\":{\"exchange\":\"NYSE\",")))
                .hasMessageContaining("universe.exchange");
    }

    /** 지정 종목은 6자리 코드만, 중복 없이 받습니다. */
    @Test
    void fixedSymbolsAreChecked() {
        String json = EngineFixtures.configJson("{\"type\":\"MOMENTUM\",\"lookbackDays\":3}", 2, 5, 7, 3, 0.5, 0, 0);
        assertThat(EngineFixtures.config(json).universe().symbols()).isEmpty();
        String head = "\"universe\":{";
        assertThat(EngineFixtures.config(json.replace(head, head + "\"symbols\":[\"005930\",\"0098T0\"],")).universe().symbols()).hasSize(2);
        assertThatThrownBy(() -> EngineFixtures.config(json.replace(head, head + "\"symbols\":[\"005930\",\"005930\"],"))).hasMessageContaining("universe.symbols");
        assertThatThrownBy(() -> EngineFixtures.config(json.replace(head, head + "\"symbols\":[5930],"))).hasMessageContaining("universe.symbols");
    }

    @Test
    void rejectsUnknownEntryType() {
        assertThatThrownBy(() -> EngineFixtures.config(EngineFixtures.configJson(
                "{\"type\":\"GUESS\"}", 2, 5, 7, 3, 0.5, 0, 0)))
                .hasMessageContaining("entry.type");
    }
}
