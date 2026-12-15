package org.shaloman.pj.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StrategyEngineTest {
    private static final String MOMENTUM = "{\"type\":\"MOMENTUM\",\"lookbackDays\":3}";

    @Test
    void viewNeverShowsFutureBars() {
        MarketDataView view = new MarketDataView(List.of(EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 104)));
        view.moveTo(EngineFixtures.day(2));
        assertThat(view.window("A", 3)).extracting(Bar::close).containsExactly(100.0, 101.0, 102.0);
        assertThat(view.window("A", 4)).isNull();
        assertThat(view.lastClose("A")).contains(102.0);
    }

    @Test
    void buysAtNextOpenWithSlippageAndCommissionAndWholeShares() {
        // A만 오름세 → 3일째(인덱스 3) 판단, 4일째 시가(=3일째 종가 103)에 매수
        SymbolSeries a = EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 104, 105);
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 50, 0, 1, 1.0, 0.001, 100));
        MarketDataView view = new MarketDataView(List.of(a));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        for (LocalDate d : EngineFixtures.days(0, 4)) engine.processDay(s, view, d, List.of("A"), true);

        Position p = s.positions.get("A");
        assertThat(p).isNotNull();
        assertThat(p.entryDate()).isEqualTo(EngineFixtures.day(4));
        double price = 103 * 1.01;                       // 슬리피지 100bp
        long qty = (long) Math.floor(10_000 / (price * 1.001));
        assertThat(p.quantity()).isEqualTo(qty);
        assertThat(p.entryPrice()).isCloseTo(price, within(1e-9));
        assertThat(s.cash).isCloseTo(10_000 - qty * price * 1.001, within(1e-6));
    }

    @Test
    void stopLossUsesOpenWhenGappingBelowStop() {
        // 매수 후 다음 날 시가부터 크게 하락(갭 하락) → 시가 체결
        SymbolSeries a = EngineFixtures.series("A", "KOSDAQ", 100, 101, 102, 103, 104, 80, 80);
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 50, 5, 1, 1.0, 0, 0));
        MarketDataView view = new MarketDataView(List.of(a));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        DayResult last = null;
        // 판단 3 → 4일째 시가 103 매수, 손절가 97.85. 5일째 시가 104(>손절가)… 6일째(인덱스 5) 시가 104, 저가 79.6 → 손절가 체결
        for (LocalDate d : EngineFixtures.days(0, 5)) last = engine.processDay(s, view, d, List.of("A"), false == d.equals(EngineFixtures.day(5)));
        Trade stop = last.trades().stream().filter(t -> "STOP_LOSS".equals(t.reason())).findFirst().orElseThrow();
        assertThat(stop.price()).isCloseTo(103 * 0.95, within(1e-9));
        assertThat(stop.tax()).isCloseTo(stop.quantity() * stop.price() * 0.002, within(1e-6));
        assertThat(s.positions).isEmpty();

        FillModel f = new FillModel(0);
        assertThat(f.stopFill(new Bar(EngineFixtures.day(9), 90, 92, 88, 91, 1), 95)).isEqualTo(90.0);
        assertThat(f.stopFill(new Bar(EngineFixtures.day(9), 99, 100, 96, 98, 1), 95)).isNaN();
    }

    @Test
    void sellsAfterHoldingPeriodAtNextOpen() {
        SymbolSeries a = EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 104, 105, 106, 107, 108);
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 2, 0, 1, 1.0, 0, 0));
        MarketDataView view = new MarketDataView(List.of(a));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        Trade sell = null;
        for (LocalDate d : EngineFixtures.days(0, 7)) {
            DayResult r = engine.processDay(s, view, d, List.of("A"), d.isBefore(EngineFixtures.day(4)));
            for (Trade t : r.trades()) if ("SELL".equals(t.side())) sell = t;
        }
        // 4일째 매수, 6일째 판단(보유 2거래일) → 7일째 시가(=6일째 종가 106) 매도
        assertThat(sell).isNotNull();
        assertThat(sell.reason()).isEqualTo("HOLD_PERIOD");
        assertThat(sell.tradeDate()).isEqualTo(EngineFixtures.day(7));
        assertThat(sell.price()).isEqualTo(106.0);
    }

    @Test
    void inverseVolatilitySizingRespectsCap() {
        PositionSizer sizer = new PositionSizer(new StrategyConfig.Sizing("INVERSE_VOLATILITY", 3, 0.5, 0));
        Map<String, Double> out = sizer.allocate(List.of("LOW", "HIGH"), Map.of("LOW", 0.01, "HIGH", 0.03), 1_000, 1_000);
        assertThat(out.get("HIGH")).isCloseTo(250.0, within(1e-9));
        assertThat(out.get("LOW")).isCloseTo(500.0, within(1e-9)); // 750 → 상한 500
    }

    @Test
    void universePicksMostVolatileAndSkipsZeroVolume() {
        SymbolSeries calm = EngineFixtures.series("CALM", "KOSPI", 100, 100.5, 100, 100.5, 100);
        SymbolSeries wild = EngineFixtures.series("WILD", "KOSPI", 100, 110, 95, 112, 90);
        SymbolSeries dead = new SymbolSeries("DEAD", "KOSPI", List.of(
                new Bar(EngineFixtures.day(0), 10, 11, 9, 10, 0), new Bar(EngineFixtures.day(1), 10, 11, 9, 10, 0),
                new Bar(EngineFixtures.day(2), 10, 11, 9, 12, 0), new Bar(EngineFixtures.day(3), 10, 11, 9, 8, 0),
                new Bar(EngineFixtures.day(4), 10, 11, 9, 13, 0)));
        MarketDataView view = new MarketDataView(List.of(calm, wild, dead));
        view.moveTo(EngineFixtures.day(4));
        UniverseSelector u = new UniverseSelector(new StrategyConfig.Universe(3, 0, 3, 1, true));
        assertThat(u.select(view, List.of("CALM", "WILD", "DEAD"))).extracting(UniverseSelector.Pick::symbol).containsExactly("WILD");
    }

    @Test
    void backtestReportsMetricsAndLiquidatesAtEnd() {
        SymbolSeries a = EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 104, 105, 104, 106, 108, 107, 109, 110);
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 2, 3, 10, 1, 1.0, 0.0005, 5));
        MarketDataView view = new MarketDataView(List.of(a));
        BacktestResult r = BacktestRunner.run(c, view, EngineFixtures.days(3, 11), List.of("A"), Map.of(), 1_000_000);
        assertThat(r.trades()).isNotEmpty();
        assertThat(r.equity()).hasSize(9);
        assertThat(r.equity().get(8).holdingsValue()).isZero();
        assertThat((Double) r.metrics().get("maxDrawdown")).isLessThanOrEqualTo(0.0);
        assertThat((Integer) r.metrics().get("tradingDays")).isEqualTo(9);
        assertThat(r.trades().stream().filter(t -> "SELL".equals(t.side())).count())
                .isEqualTo(r.trades().stream().filter(t -> "BUY".equals(t.side())).count());
    }

    @Test
    void manualOrdersMergeBuysAndSellPartially() {
        SymbolSeries a = EngineFixtures.series("A", "KOSPI", 100, 110, 120, 130, 140);
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 50, 0, 1, 1.0, 0, 0));
        MarketDataView view = new MarketDataView(List.of(a));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        // 1일째 시가 100에 1,000원 → 10주, 2일째 시가 110에 1,100원 → 10주 추가(평균 105)
        s.pending.add(PendingOrder.buy("A", 1_000, "MANUAL", EngineFixtures.day(0), "수동"));
        engine.processDay(s, view, EngineFixtures.day(1), List.of(), false);
        s.pending.add(PendingOrder.buy("A", 1_100, "MANUAL", EngineFixtures.day(1), "수동"));
        engine.processDay(s, view, EngineFixtures.day(2), List.of(), false);
        Position p = s.positions.get("A");
        assertThat(p.quantity()).isEqualTo(20);
        assertThat(p.entryPrice()).isCloseTo(105.0, within(1e-9));
        assertThat(p.entryDate()).isEqualTo(EngineFixtures.day(1));
        // 3일째 시가 120에 5주 매도 → 실현손익 = 5×120 − 세금 0.2% − 원가 1/4
        s.pending.add(new PendingOrder("A", "SELL", 0, 5, "MANUAL", EngineFixtures.day(2), "수동", "r1"));
        DayResult r = engine.processDay(s, view, EngineFixtures.day(3), List.of(), false);
        OrderOutcome o = r.outcomes().get(0);
        assertThat(o.status()).isEqualTo("FILLED");
        assertThat(o.order().ref()).isEqualTo("r1");
        assertThat(o.trade().realizedPnl()).isCloseTo(600 - 600 * 0.002 - 2_100 / 4.0, within(1e-6));
        assertThat(s.positions.get("A").quantity()).isEqualTo(15);
        // 보유하지 않은 종목 매도와 0주 매수는 취소 사유를 남깁니다
        s.pending.add(PendingOrder.sellAll("B", "MANUAL", EngineFixtures.day(3), null));
        s.pending.add(PendingOrder.buy("A", 50, "MANUAL", EngineFixtures.day(3), null));
        r = engine.processDay(s, view, EngineFixtures.day(4), List.of(), false);
        assertThat(r.outcomes()).extracting(OrderOutcome::status).containsExactly("CANCELLED", "CANCELLED");
    }
}
