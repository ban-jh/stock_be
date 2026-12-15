package org.shaloman.pj.engine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 결과 지표. 수익률·비율은 소수(0.12 = 12%)입니다. 연환산은 1년 252거래일, 무위험 수익률 0으로 계산합니다.
 */
public final class Metrics {
    private Metrics() {}

    /**
     * 자산 곡선과 체결 목록으로 지표를 계산합니다. 계산할 수 없는 값(예: 매도가 없을 때 승률)은 null입니다.
     * <ul>
     *   <li>totalReturn 총수익률 = 마지막 자산 ÷ 시작 현금 − 1</li>
     *   <li>annualReturn 연환산 수익률 = (마지막 ÷ 시작)^(1/연수) − 1, 연수 = 거래일 수 ÷ 252</li>
     *   <li>maxDrawdown 최대 낙폭 = 이전 최고 자산 대비 가장 크게 떨어진 비율(음수)</li>
     *   <li>volatility 연환산 변동성 = 일간 수익률 표준편차 × √252</li>
     *   <li>sharpe 샤프 비율 = 일간 평균 수익률 ÷ 표준편차 × √252 (무위험 수익률 0)</li>
     *   <li>winRate 승률 = 이익 난 매도 ÷ 전체 매도, averageProfit = 매도 1건 평균 실현손익(원)</li>
     *   <li>turnover 연 회전율 = 총 매수 금액 ÷ 평균 자산 ÷ 연수</li>
     *   <li>totalCommission·totalTax·totalCost 비용 합계(원), tradeCount 체결 수, buyCount 매수 수, closedTrades 매도 수</li>
     *   <li>limitDownStopCount 하한가 부근 손절 수(실제로는 못 팔았을 수 있는 건수)</li>
     *   <li>benchmarkReturn 같은 기간 비교 지수 수익률, excessReturn 초과 수익률</li>
     * </ul>
     *
     * @param equity      거래일별 자산(날짜 오름차순)
     * @param trades      모든 체결
     * @param initialCash 시작 현금(원)
     */
    public static Map<String, Object> compute(List<EquityPoint> equity, List<Trade> trades, double initialCash) {
        Map<String, Object> m = new LinkedHashMap<>();
        int n = equity.size();
        m.put("tradingDays", n);
        if (n == 0) return m;
        double last = equity.get(n - 1).totalEquity();
        double total = last / initialCash - 1;
        double years = n / 252.0;
        m.put("finalEquity", round(last, 0));
        m.put("totalReturn", round(total, 6));
        m.put("annualReturn", years > 0 && last > 0 ? round(Math.pow(last / initialCash, 1 / years) - 1, 6) : null);

        // 한 번 순회하며 최대 낙폭(peak 대비)과 일간 수익률 합·제곱합을 함께 계산
        double peak = initialCash, mdd = 0, sum = 0, sumSq = 0, prev = initialCash;
        for (EquityPoint p : equity) {
            peak = Math.max(peak, p.totalEquity());
            mdd = Math.min(mdd, p.totalEquity() / peak - 1);
            double r = p.totalEquity() / prev - 1;
            sum += r;
            sumSq += r * r;
            prev = p.totalEquity();
        }
        double mean = sum / n;
        // 표본 표준편차
        double sd = n > 1 ? Math.sqrt(Math.max(0, (sumSq - n * mean * mean) / (n - 1))) : 0;
        m.put("maxDrawdown", round(mdd, 6));
        m.put("volatility", round(sd * Math.sqrt(252), 6));
        m.put("sharpe", sd > 0 ? round(mean / sd * Math.sqrt(252), 4) : null);

        // 체결 집계. realizedPnl이 있는 체결 = 매도(손절·정리 포함)
        int sells = 0, wins = 0, buys = 0;
        double pnlSum = 0, commission = 0, tax = 0, bought = 0;
        for (Trade t : trades) {
            commission += t.commission();
            tax += t.tax();
            if ("BUY".equals(t.side())) { buys++; bought += t.quantity() * t.price(); }
            if (t.realizedPnl() != null) {
                sells++;
                pnlSum += t.realizedPnl();
                if (t.realizedPnl() > 0) wins++;
            }
        }
        double avgEquity = equity.stream().mapToDouble(EquityPoint::totalEquity).average().orElse(initialCash);
        m.put("buyCount", buys);
        m.put("closedTrades", sells);
        m.put("winRate", sells > 0 ? round((double) wins / sells, 4) : null);
        m.put("averageProfit", sells > 0 ? round(pnlSum / sells, 0) : null);
        m.put("turnover", years > 0 ? round(bought / avgEquity / years, 4) : null);
        m.put("totalCommission", round(commission, 0));
        m.put("totalTax", round(tax, 0));
        m.put("totalCost", round(commission + tax, 0));
        m.put("tradeCount", trades.size());
        m.put("limitDownStopCount", trades.stream().filter(Trade::limitDownFlag).count());

        Double b0 = equity.get(0).benchmark(), b1 = equity.get(n - 1).benchmark();
        // 첫날 자산은 이미 첫날 등락을 반영하므로, 지수도 첫날 종가를 기준으로 비교합니다.
        if (b0 != null && b1 != null && b0 > 0) {
            double bench = b1 / b0 - 1;
            m.put("benchmarkReturn", round(bench, 6));
            m.put("excessReturn", round((last / equity.get(0).totalEquity() - 1) - bench, 6));
        }
        return m;
    }

    /** 소수 digits자리 반올림. NaN·무한대는 JSON에 넣을 수 없어 null로 바꿉니다. */
    private static Double round(double v, int digits) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return null;
        double f = Math.pow(10, digits);
        return Math.round(v * f) / f;
    }
}
