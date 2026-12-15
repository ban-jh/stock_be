package org.shaloman.pj.engine;

/**
 * 수수료와 매도 세금을 계산합니다.
 * 비율은 전략 설정의 {@code costs}에서만 받습니다. 실제 요율은 사용자가 확인해 정하는 값이라
 * 코드에 숫자를 고정하지 않습니다(docs/05-user-decisions.md A1).
 */
public final class CostModel {
    private final StrategyConfig.Costs costs;

    /** @param costs 전략 설정의 비용 항목(소수 비율, 예: 0.00015 = 0.015%) */
    public CostModel(StrategyConfig.Costs costs) { this.costs = costs; }

    /** 매수·매도 공통 수수료(원) = 체결 금액 × 수수료율. */
    public double commission(double amount) { return amount * costs.commissionRate(); }

    /**
     * 매도 세금(원) = 매도 금액 × 시장별 세율. 매수에는 세금이 없습니다.
     *
     * @param exchange KOSDAQ이면 코스닥 세율, 그 밖(KOSPI)은 코스피 세율
     */
    public double sellTax(double amount, String exchange) {
        double rate = "KOSDAQ".equals(exchange) ? costs.sellTaxRateKosdaq() : costs.sellTaxRateKospi();
        return amount * rate;
    }

    /** 수수료율(소수). 매수 가능 주식 수를 계산할 때 수수료까지 감안하려고 씁니다. */
    public double commissionRate() { return costs.commissionRate(); }
}
