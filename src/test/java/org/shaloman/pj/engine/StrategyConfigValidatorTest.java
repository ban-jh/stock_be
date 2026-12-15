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

    @Test
    void rejectsUnknownEntryType() {
        assertThatThrownBy(() -> EngineFixtures.config(EngineFixtures.configJson(
                "{\"type\":\"GUESS\"}", 2, 5, 7, 3, 0.5, 0, 0)))
                .hasMessageContaining("entry.type");
    }
}
