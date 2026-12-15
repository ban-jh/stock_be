package org.shaloman.pj.engine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 새로 살 종목에 돈을 나눕니다. M1 같은 금액(EQUAL_WEIGHT)은 예산을 종목 수로 똑같이 나누고, 아래는 M2 설명입니다.
 * <p>
 * M2 변동성 반비례 배분입니다. 많이 흔들리는 종목에는 적게, 덜 흔들리는 종목에는 많이 배분해
 * 종목마다 위험이 비슷해지도록 합니다.
 * <pre>
 *   종목 i 금액 = 예산 × (1/σᵢ) ÷ Σ(1/σⱼ),  단 총자산 × maxPositionWeight 이하
 * </pre>
 * 상한에 걸려 남은 금액은 다른 종목에 다시 나누지 않고 현금으로 둡니다(보수적).
 * 주식 수는 체결 때 정수로 내림하고 남은 돈도 현금으로 둡니다.
 */
public final class PositionSizer {
    private final StrategyConfig.Sizing rule;

    public PositionSizer(StrategyConfig.Sizing rule) { this.rule = rule; }

    /**
     * @param symbols    새로 살 종목(순위순)
     * @param volatility 종목별 변동성(0보다 큼, {@link UniverseSelector}가 보장)
     * @param budget     이번에 새로 쓸 수 있는 금액(원)
     * @param equity     판단일 총자산(원). 한 종목 상한 계산 기준
     * @return 종목별 매수 예산(원). 입력 순서를 유지합니다
     */
    public Map<String, Double> allocate(List<String> symbols, Map<String, Double> volatility, double budget, double equity) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (symbols.isEmpty() || budget <= 0) return out;
        boolean equal = "EQUAL_WEIGHT".equals(rule.type());
        double inv = 0;  // Σ(1/σ)
        for (String s : symbols) inv += 1 / volatility.get(s);
        double cap = equity * rule.maxPositionWeight();
        for (String s : symbols) {
            double amount = Math.min(equal ? budget / symbols.size() : budget * (1 / volatility.get(s)) / inv, cap);
            if (amount > 0) out.put(s, amount);
        }
        return out;
    }
}
