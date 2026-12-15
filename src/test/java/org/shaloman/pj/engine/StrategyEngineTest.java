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

    /** S4: 보유 기간이 찼을 때 종가가 매수가보다 높으면 계속 보유하고, 어제까지의 최고가에서 10% 내려오면 그 가격에 팝니다. */
    @Test
    void keepsRisingPositionAndSellsOnDropFromPeak() {
        List<Trade> sells = runExit(100, 101, 102, 103, 104, 105, 110, 120, 125, 100);
        assertThat(sells).hasSize(1);
        assertThat(sells.get(0).reason()).isEqualTo("TRAILING_STOP");
        assertThat(sells.get(0).tradeDate()).isEqualTo(EngineFixtures.day(9));
        // 최고가 = 8일째 고가 125 × 1.005, 9일째 시가 125에서 장중에 기준가를 지나감
        assertThat(sells.get(0).price()).isCloseTo(125 * 1.005 * 0.9, within(1e-9));
    }

    /** S4를 켜도 보유 기간이 찼을 때 매수가보다 낮으면 예정대로 다음 날 시가에 팝니다. */
    @Test
    void sellsAtHoldingPeriodWhenNotRising() {
        List<Trade> sells = runExit(100, 101, 102, 103, 102, 101, 100, 99);
        assertThat(sells).hasSize(1);
        assertThat(sells.get(0).reason()).isEqualTo("HOLD_PERIOD");
        assertThat(sells.get(0).tradeDate()).isEqualTo(EngineFixtures.day(7));
    }

    /** 3일째 판단 → 4일째 매수, 보유 2거래일·손절 20%·최고가 대비 10%로 돌려 매도만 모읍니다. 이후 재매수는 막습니다. */
    private static List<Trade> runExit(double... closes) {
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 2, 20, 1, 1.0, 0, 0)
                .replace("\"stopLossPct\":20.0", "\"stopLossPct\":20.0,\"trailingStopPct\":10"));
        MarketDataView view = new MarketDataView(List.of(EngineFixtures.series("A", "KOSPI", closes)));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        List<Trade> sells = new java.util.ArrayList<>();
        for (LocalDate d : EngineFixtures.days(0, closes.length - 1)) {
            for (Trade t : engine.processDay(s, view, d, List.of("A"), d.isBefore(EngineFixtures.day(4))).trades()) {
                if ("SELL".equals(t.side())) sells.add(t);
            }
        }
        return sells;
    }

    /** 거래정지일(직전 종가로 채운 거래량 0 일봉)에는 매수는 취소, 매도는 거래가 다시 열리는 날로 미루고, 손절도 하지 않습니다. */
    @Test
    void doesNotTradeOnZeroVolumeDays() {
        List<Bar> bars = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) bars.add(new Bar(EngineFixtures.day(i), 100, 101, 99, 100, i == 1 || i == 3 ? 0 : 1000));
        MarketDataView view = new MarketDataView(List.of(new SymbolSeries("A", "KOSPI", bars)));
        StrategyEngine engine = new StrategyEngine(EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 50, 0, 1, 1.0, 0, 0)));
        EngineState s = new EngineState(10_000);
        s.pending.add(PendingOrder.buy("A", 1_000, "MANUAL", EngineFixtures.day(0), null));
        assertThat(engine.processDay(s, view, EngineFixtures.day(1), List.of(), false).outcomes().get(0).status()).isEqualTo("CANCELLED");
        s.pending.add(PendingOrder.buy("A", 1_000, "MANUAL", EngineFixtures.day(1), null));
        engine.processDay(s, view, EngineFixtures.day(2), List.of(), false);
        s.pending.add(PendingOrder.sellAll("A", "HOLD_PERIOD", EngineFixtures.day(2), null));
        assertThat(engine.processDay(s, view, EngineFixtures.day(3), List.of(), false).outcomes().get(0).status()).isEqualTo("CARRIED");
        assertThat(engine.processDay(s, view, EngineFixtures.day(4), List.of(), false).outcomes().get(0).status()).isEqualTo("FILLED");
    }

    /** S5: 기간 제한 없이 보유하다가 목표가에 닿는 날 목표가에 팔고, 닿기 전에는 떨어져도 팔지 않습니다. */
    @Test
    void holdsWithoutLimitUntilTakeProfit() {
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 0, 0, 1, 1.0, 0, 0)
                .replace("\"stopLossPct\":0.0", "\"stopLossPct\":0.0,\"takeProfitPct\":10"));
        MarketDataView view = new MarketDataView(List.of(EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 60, 50, 80, 120)));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        List<Trade> sells = new java.util.ArrayList<>();
        for (LocalDate d : EngineFixtures.days(0, 7)) {
            for (Trade t : engine.processDay(s, view, d, List.of("A"), d.isBefore(EngineFixtures.day(4))).trades()) if ("SELL".equals(t.side())) sells.add(t);
        }
        assertThat(sells).hasSize(1);
        assertThat(sells.get(0).reason()).isEqualTo("TAKE_PROFIT");
        assertThat(sells.get(0).tradeDate()).isEqualTo(EngineFixtures.day(7));
        assertThat(sells.get(0).price()).isCloseTo(103 * 1.1, within(1e-9));
        // 시가가 이미 목표가보다 높으면(갭 상승) 시가, 고가가 못 미치면 팔지 않음
        FillModel f = new FillModel(0);
        assertThat(f.targetFill(new Bar(EngineFixtures.day(9), 120, 125, 118, 121, 1), 110)).isEqualTo(120.0);
        assertThat(f.targetFill(new Bar(EngineFixtures.day(9), 100, 109, 99, 105, 1), 110)).isNaN();
    }

    /** U5: 1주 가격이 상한보다 비싼 종목은 후보에서 뺍니다. */
    @Test
    void universeSkipsSharesAbovePriceCap() {
        MarketDataView view = new MarketDataView(List.of(EngineFixtures.series("CHEAP", "KOSPI", 100, 101, 100, 101),
                EngineFixtures.series("DEAR", "KOSPI", 1000, 1200, 900, 1100)));
        view.moveTo(EngineFixtures.day(3));
        UniverseSelector u = new UniverseSelector(new StrategyConfig.Universe(3, 0, 3, 10, true, 500, 0, List.of(), ""));
        assertThat(u.select(view, List.of("CHEAP", "DEAR"))).extracting(UniverseSelector.Pick::symbol).containsExactly("CHEAP");
    }

    /** U6·U7: 거래대금 상위에서만 변동성 순으로 고르고, 지정 종목이 있으면 그 안에서만 고릅니다. */
    @Test
    void universeUsesPopularityAndFixedSymbols() {
        MarketDataView view = new MarketDataView(List.of(
                EngineFixtures.series("BIGCALM", "KOSPI", 1000, 1010, 1000, 1010),
                EngineFixtures.series("BIGWILD", "KOSPI", 1000, 1100, 1000, 1100),
                EngineFixtures.series("SMALLWILD", "KOSPI", 10, 13, 10, 13)));
        view.moveTo(EngineFixtures.day(3));
        List<String> all = List.of("BIGCALM", "BIGWILD", "SMALLWILD");
        UniverseSelector popular = new UniverseSelector(new StrategyConfig.Universe(3, 0, 3, 10, true, 0, 2, List.of(), ""));
        assertThat(popular.select(view, all)).extracting(UniverseSelector.Pick::symbol).containsExactly("BIGWILD", "BIGCALM");
        UniverseSelector fixed = new UniverseSelector(new StrategyConfig.Universe(3, 0, 3, 10, true, 0, 0, List.of("SMALLWILD"), ""));
        assertThat(fixed.select(view, all)).extracting(UniverseSelector.Pick::symbol).containsExactly("SMALLWILD");
    }

    /** S6·B6·M1·U8: 순위 안의 종목은 교체일에도 그대로 두고, 밖으로 나간 종목만 팔아 같은 금액으로 새 종목을 삽니다. */
    @Test
    void rotatesOnlySymbolsOutOfRank() {
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson("{\"type\":\"LIQUIDITY_RANK\"}", 3, 0, 0, 2, 0.5, 0, 0)
                .replace("\"stopLossPct\":0.0", "\"stopLossPct\":0.0,\"sellWhenOutOfRank\":true")
                .replace("INVERSE_VOLATILITY", "EQUAL_WEIGHT").replace("\"universe\":{", "\"universe\":{\"exchange\":\"KOSPI\","));
        // 거래량이 같으므로 값이 비싼 순서가 거래대금 순서. B는 뒤에 값이 떨어져 C에 밀리고, Q는 코스닥이라 제외
        MarketDataView view = new MarketDataView(List.of(
                EngineFixtures.series("A", "KOSPI", 300, 301, 300, 301, 300, 301, 300, 301),
                EngineFixtures.series("B", "KOSPI", 200, 201, 200, 201, 50, 51, 50, 51),
                EngineFixtures.series("C", "KOSPI", 100, 101, 100, 101, 100, 101, 100, 101),
                EngineFixtures.series("Q", "KOSDAQ", 900, 901, 900, 901, 900, 901, 900, 901)));
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        List<Trade> trades = new java.util.ArrayList<>();
        for (LocalDate d : EngineFixtures.days(3, 7)) trades.addAll(engine.processDay(s, view, d, List.of("A", "B", "C", "Q"), true).trades());
        assertThat(trades).extracting(t -> t.side() + t.symbol() + t.reason())
                .containsExactly("BUYAENTRY", "BUYBENTRY", "SELLBRANK_OUT", "BUYCENTRY");
        assertThat(trades.get(0).quantity()).isEqualTo(16);  // 5,000원 ÷ 301원
        assertThat(trades.get(1).quantity()).isEqualTo(24);  // 5,000원 ÷ 201원
        assertThat(s.positions.keySet()).containsExactlyInAnyOrder("A", "C");
    }

    /** T1: 지수가 평균 위면 사고, 평균 아래이거나 지수 일봉이 없거나 모자라면 사지 않습니다. */
    @Test
    void marketTrendBlocksNewEntries() {
        SymbolSeries a = EngineFixtures.series("A", "KOSPI", 100, 101, 102, 103, 104, 105);
        assertThat(buys(a, EngineFixtures.series("KOSPI", "KOSPI", 10, 11, 12, 13, 14, 15), 3, 0)).isEqualTo(1);
        assertThat(buys(a, EngineFixtures.series("KOSPI", "KOSPI", 15, 14, 13, 12, 11, 10), 3, 0)).isZero();
        assertThat(buys(a, EngineFixtures.series("KOSPI", "KOSPI", 10, 11, 12, 13, 14, 15), 50, 0)).isZero();
        assertThat(buys(a, null, 3, 0)).isZero();
    }

    /** T2: 3일 수익률은 플러스여도 종가가 자기 5일 평균 아래면 사지 않습니다. */
    @Test
    void symbolTrendBlocksEntriesBelowOwnAverage() {
        SymbolSeries rebound = EngineFixtures.series("A", "KOSPI", 200, 180, 100, 101, 102, 103, 104);
        assertThat(buys(rebound, null, 0, 0)).isEqualTo(1);
        assertThat(buys(rebound, null, 0, 5)).isZero();
    }

    /** 추세 조건을 넣고 일봉이 있는 날을 모두 돌려 매수 체결 수를 셉니다. */
    private static long buys(SymbolSeries a, SymbolSeries market, int marketMa, int symbolMa) {
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(MOMENTUM, 1, 50, 0, 1, 1.0, 0, 0)
                .replace("\"entry\":", "\"trend\":{\"marketMaDays\":" + marketMa + ",\"symbolMaDays\":" + symbolMa + "},\"entry\":"));
        MarketDataView view = new MarketDataView(List.of(a), market);
        StrategyEngine engine = new StrategyEngine(c);
        EngineState s = new EngineState(10_000);
        long n = 0;
        for (LocalDate d : EngineFixtures.days(0, a.size() - 1)) {
            n += engine.processDay(s, view, d, List.of("A"), true).trades().stream().filter(t -> "BUY".equals(t.side())).count();
        }
        return n;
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
        UniverseSelector u = new UniverseSelector(new StrategyConfig.Universe(3, 0, 3, 1, true, 0, 0, List.of(), ""));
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
