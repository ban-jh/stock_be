package org.shaloman.pj.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * 판단일마다 매수 후보(유니버스)를 고릅니다. 적용 순서:
 * <ol>
 *   <li>U7: 지정 종목이 있으면 그 종목만 봄</li>
 *   <li>U8: 거래소를 한정했으면 그 거래소 종목만 봄</li>
 *   <li>U4: 최근 liquidityLookbackDays 동안 거래량 0인 날이 있으면 제외(설정에서 켠 경우)</li>
 *   <li>U5: 판단일 종가가 1주 가격 상한보다 비싸면 제외(상한을 쓰는 경우)</li>
 *   <li>U1: 평균 거래대금이 하한보다 적으면 제외(사고팔기 어려운 종목)</li>
 *   <li>U6: 평균 거래대금 상위 liquidityTopCount개(인기 종목)만 남김(쓰는 경우)</li>
 *   <li>U2: 변동성이 큰 순서로 universeSize개만 남김</li>
 * </ol>
 * 보통주·상장 상태·사용자 제외 종목 필터는 후보 목록을 만드는 쪽(종목 마스터, {@code aim_instrument})에서 이미 적용합니다.
 * 판단일 당일 일봉이 없는 종목(거래정지 등)은 {@link MarketDataView#window}가 null을 돌려 자동으로 빠집니다.
 */
public final class UniverseSelector {
    /**
     * 후보로 남은 종목 한 개.
     *
     * @param symbol          종목코드
     * @param volatility      변동성(일간 수익률 표준편차). 자금 배분에도 씁니다
     * @param avgTradingValue 평균 거래대금(원)
     */
    public record Pick(String symbol, double volatility, double avgTradingValue) {}

    private final StrategyConfig.Universe rule;

    public UniverseSelector(StrategyConfig.Universe rule) { this.rule = rule; }

    /**
     * @param view       판단일 기준 데이터
     * @param candidates 후보 종목코드 목록
     * @return 변동성 내림차순 후보(최대 universeSize개). 같으면 종목코드 순
     */
    public List<Pick> select(MarketDataView view, Collection<String> candidates) {
        // 거래대금 계산 기간과 변동성 계산 기간(수익률 n개 → 일봉 n+1개) 중 긴 쪽만큼 필요
        int need = Math.max(rule.liquidityLookbackDays(), rule.volatilityLookbackDays() + 1);
        List<Pick> passed = new ArrayList<>();
        for (String symbol : candidates) {
            if (!rule.symbols().isEmpty() && !rule.symbols().contains(symbol)) continue;
            if (!rule.exchange().isEmpty() && !rule.exchange().equals(view.exchange(symbol))) continue;
            Bar[] w = view.window(symbol, need);
            if (w == null) continue;  // 데이터 부족 또는 오늘 거래 없음
            if (rule.maxPriceKrw() > 0 && w[w.length - 1].close() > rule.maxPriceKrw()) continue;
            if (rule.excludeZeroVolumeDays()) {
                boolean zero = false;
                for (int i = w.length - rule.liquidityLookbackDays(); i < w.length; i++) {
                    if (w[i].volume() <= 0) { zero = true; break; }
                }
                if (zero) continue;
            }
            double value = Indicators.avgTradingValue(w, rule.liquidityLookbackDays());
            if (value < rule.minAvgTradingValueKrw()) continue;
            double vol = Indicators.volatility(w, rule.volatilityLookbackDays());
            if (!(vol > 0)) continue;  // 변동성 0이면 반비례 배분(1/σ)을 할 수 없어 제외
            passed.add(new Pick(symbol, vol, value));
        }
        if (rule.liquidityTopCount() > 0 && passed.size() > rule.liquidityTopCount()) {
            passed.sort(Comparator.comparingDouble(Pick::avgTradingValue).reversed().thenComparing(Pick::symbol));
            passed = new ArrayList<>(passed.subList(0, rule.liquidityTopCount()));
        }
        passed.sort(Comparator.comparingDouble(Pick::volatility).reversed().thenComparing(Pick::symbol));
        return passed.size() > rule.universeSize() ? new ArrayList<>(passed.subList(0, rule.universeSize())) : passed;
    }
}
