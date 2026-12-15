package org.shaloman.pj.engine;

/**
 * 가상 체결 가격을 계산합니다.
 * <ul>
 *   <li>슬리피지: 실제 주문은 원하는 가격보다 조금 불리하게 체결되는 것을 흉내 냅니다. 매수는 가격을 올리고, 매도는 내립니다.</li>
 *   <li>손절: 장중에 손절가에 닿으면 손절가로 판 것으로 봅니다. 단, 시가부터 이미 손절가 아래(갭 하락)였다면
 *       손절가에 팔 기회가 없었으므로 시가로 체결합니다. 실제보다 좋게 계산하지 않기 위한 규칙입니다.</li>
 * </ul>
 */
public final class FillModel {
    /** 슬리피지 비율(소수). bps ÷ 10,000. 예: 10bps = 0.001 = 0.1% */
    private final double slip;

    /** @param slippageBps 슬리피지(bp, 1bp = 0.01%) */
    public FillModel(double slippageBps) { this.slip = slippageBps / 10_000.0; }

    /** 매수 체결가 = 시가 × (1 + 슬리피지). */
    public double buyPrice(double open) { return open * (1 + slip); }

    /** 매도 체결가 = 기준 가격 × (1 − 슬리피지). */
    public double sellPrice(double raw) { return raw * (1 - slip); }

    /**
     * 목표 수익 매도(S5) 발동 여부와 체결가를 계산합니다.
     *
     * @param bar         오늘 일봉
     * @param targetPrice 목표가(원)
     * @return 체결가(슬리피지 반영). 시가가 이미 목표가 이상이면 시가, 장중에 닿으면 목표가. 고가가 목표가보다 낮으면 {@code NaN}
     */
    public double targetFill(Bar bar, double targetPrice) {
        if (bar.high() < targetPrice) return Double.NaN;
        return sellPrice(Math.max(bar.open(), targetPrice));
    }

    /**
     * 손절 발동 여부와 체결가를 계산합니다.
     *
     * @param bar       오늘 일봉
     * @param stopPrice 손절가(원)
     * @return 손절 체결가(슬리피지 반영). 오늘 저가가 손절가보다 높아 발동하지 않으면 {@code NaN}
     */
    public double stopFill(Bar bar, double stopPrice) {
        if (bar.low() > stopPrice) return Double.NaN;
        // 시가가 이미 손절가 이하면 갭 하락: 시가로 체결. 아니면 장중에 손절가에 닿은 것으로 봄
        double raw = bar.open() <= stopPrice ? bar.open() : stopPrice;
        return sellPrice(raw);
    }
}
