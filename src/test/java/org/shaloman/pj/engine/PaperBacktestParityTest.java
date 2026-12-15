package org.shaloman.pj.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 5단계 검증: 같은 데이터로 백테스트와 PAPER(매일 상태를 저장했다가 다시 불러와 하루씩 처리)의 결과가 같은지 확인합니다.
 * PAPER 저장 방식(대기 주문 JSON, 보유 소수 4~8자리 저장)을 흉내 내어 날마다 왕복시킵니다. 데이터는 합성 값입니다.
 */
class PaperBacktestParityTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void stepwisePersistedRunMatchesBacktest() { assertParity(0); }

    /** 최고가·계속 보유 상태도 저장했다가 되살려야 결과가 같습니다. */
    @Test
    void stepwisePersistedRunMatchesBacktestWithTrailingStop() { assertParity(5); }

    /** @param trailingPct 최고가 대비 하락 매도(%). 0이면 사용 안 함 */
    private static void assertParity(double trailingPct) {
        Random rnd = new Random(42);
        List<SymbolSeries> all = new ArrayList<>();
        for (int s = 0; s < 12; s++) {
            double[] closes = new double[120];
            double p = 1_000 + 100 * s;
            for (int i = 0; i < closes.length; i++) { p *= 1 + (rnd.nextGaussian() * 0.03 + 0.001); closes[i] = Math.round(p); }
            all.add(EngineFixtures.series("S" + s, s % 2 == 0 ? "KOSPI" : "KOSDAQ", closes));
        }
        List<String> symbols = all.stream().map(SymbolSeries::symbol).toList();
        StrategyConfig c = EngineFixtures.config(EngineFixtures.configJson(
                "{\"type\":\"MOMENTUM\",\"lookbackDays\":5}", 2, 4, 6, 3, 0.4, 0.00015, 10)
                .replace("\"stopLossPct\":6.0", "\"stopLossPct\":6.0,\"trailingStopPct\":" + trailingPct));
        List<LocalDate> days = EngineFixtures.days(10, 119);

        BacktestResult bt = BacktestRunner.run(c, new MarketDataView(all), days, symbols, Map.of(), 10_000_000);

        StrategyEngine engine = new StrategyEngine(c);
        MarketDataView view = new MarketDataView(all);
        EngineState state = new EngineState(10_000_000);
        List<Trade> paperTrades = new ArrayList<>();
        List<Double> paperEquity = new ArrayList<>();
        for (int i = 0; i < days.size() - 1; i++) {
            DayResult r = engine.processDay(state, view, days.get(i), symbols, true);
            paperTrades.addAll(r.trades());
            paperEquity.add(r.totalEquity());
            state = roundTrip(state);
        }

        List<Trade> btTrades = bt.trades().stream().filter(t -> !t.tradeDate().equals(days.get(days.size() - 1))).toList();
        assertThat(paperTrades).isNotEmpty();
        assertThat(paperTrades.stream().anyMatch(t -> "TRAILING_STOP".equals(t.reason()))).isEqualTo(trailingPct > 0);
        assertThat(paperTrades).hasSameSizeAs(btTrades);
        for (int i = 0; i < btTrades.size(); i++) {
            Trade a = btTrades.get(i), b = paperTrades.get(i);
            assertThat(b.symbol()).isEqualTo(a.symbol());
            assertThat(b.side()).isEqualTo(a.side());
            assertThat(b.tradeDate()).isEqualTo(a.tradeDate());
            assertThat(b.quantity()).isEqualTo(a.quantity());
            assertThat(b.price()).isCloseTo(a.price(), within(1e-6));
        }
        for (int i = 0; i < paperEquity.size(); i++) {
            assertThat(paperEquity.get(i)).isCloseTo(bt.equity().get(i).totalEquity(), within(0.01));
        }
    }

    /** PaperRunService가 DB에 저장하는 형태(소수 자릿수, JSON 대기 주문)로 바꿨다가 되돌립니다. */
    private static EngineState roundTrip(EngineState s) {
        EngineState r = new EngineState(round(s.cash, 4));
        r.dayIndex = s.dayIndex;
        for (Position p : s.positions.values()) {
            r.positions.put(p.symbol(), new Position(p.symbol(), p.exchange(), p.quantity(), round(p.entryPrice(), 8),
                    round(p.entryCost(), 4), p.entryDate(), p.entryDayIndex(),
                    round(p.peakPrice(), 8), p.trailing()));
        }
        String json = JSON.writeValueAsString(s.pending);
        r.pending.addAll(JSON.readValue(json, new TypeReference<List<PendingOrder>>() {}));
        return r;
    }

    private static double round(double v, int digits) {
        return java.math.BigDecimal.valueOf(v).setScale(digits, java.math.RoundingMode.HALF_UP).doubleValue();
    }
}
