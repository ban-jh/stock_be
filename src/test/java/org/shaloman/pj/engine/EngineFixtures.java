package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 테스트용 합성 일봉과 설정. 실제 시장 데이터가 아닙니다. */
public final class EngineFixtures {
    static final LocalDate D0 = LocalDate.of(2025, 1, 1);
    static final JsonMapper JSON = JsonMapper.builder().build();

    private EngineFixtures() {}

    static LocalDate day(int i) { return D0.plusDays(i); }

    static List<LocalDate> days(int from, int toInclusive) {
        List<LocalDate> out = new ArrayList<>();
        for (int i = from; i <= toInclusive; i++) out.add(day(i));
        return out;
    }

    /** 종가 배열로 일봉을 만듭니다. 시가=전일 종가, 고가/저가=시가·종가 ±0.5%, 거래량 1,000. */
    static SymbolSeries series(String symbol, String exchange, double... closes) {
        List<Bar> bars = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            double open = i == 0 ? closes[0] : closes[i - 1];
            double hi = Math.max(open, closes[i]) * 1.005, lo = Math.min(open, closes[i]) * 0.995;
            bars.add(new Bar(day(i), open, hi, lo, closes[i], 1000));
        }
        return new SymbolSeries(symbol, exchange, bars);
    }

    public static String configJson(String entry, int rebalance, int hold, double stop, int maxPositions, double maxWeight,
                             double commission, double slippageBps) {
        return """
            {"schemaVersion":1,"market":"KR","rebalanceEveryTradingDays":%d,
             "universe":{"liquidityLookbackDays":3,"minAvgTradingValueKrw":0,"volatilityLookbackDays":3,"universeSize":10,"excludeZeroVolumeDays":true},
             "entry":%s,
             "exit":{"holdTradingDays":%d,"stopLossPct":%s},
             "sizing":{"type":"INVERSE_VOLATILITY","maxPositions":%d,"maxPositionWeight":%s,"minimumCashRatio":0},
             "costs":{"commissionRate":%s,"sellTaxRateKospi":0.002,"sellTaxRateKosdaq":0.002,"slippageBps":%s}}
            """.formatted(rebalance, entry, hold, stop, maxPositions, maxWeight, commission, slippageBps);
    }

    static StrategyConfig config(String json) {
        JsonNode node = JSON.readTree(json);
        return StrategyConfigValidator.parse(node);
    }
}
