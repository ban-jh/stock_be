package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 날짜를 순회하며 {@link StrategyEngine}을 돌리고 결과를 모읍니다. DB를 모릅니다.
 * calendar는 시험 기간 안의 거래일(오름차순)이며, 데이터는 그보다 앞선 준비 구간까지 들어 있어야 합니다.
 */
public final class BacktestRunner {
    private BacktestRunner() {}

    /**
     * 백테스트 한 번을 돌립니다.
     *
     * @param config      전략 설정(비용 설정 적용 후)
     * @param view        시세 창. 준비 구간 + 시험 기간 일봉이 들어 있어야 함
     * @param calendar    시험 기간 거래일(오름차순, 비교 지수 일봉 날짜)
     * @param candidates  매수 후보 종목코드
     * @param benchmark   날짜 → 비교 지수 종가
     * @param initialCash 시작 현금(원, 가상)
     * @throws IllegalArgumentException 시험 기간에 거래일이 없을 때
     */
    public static BacktestResult run(StrategyConfig config, MarketDataView view, List<LocalDate> calendar,
                                     Collection<String> candidates, Map<LocalDate, Double> benchmark, double initialCash) {
        if (calendar.isEmpty()) throw new IllegalArgumentException("시험 기간에 거래일이 없습니다");
        StrategyEngine engine = new StrategyEngine(config);
        EngineState state = new EngineState(initialCash);
        List<EquityPoint> equity = new ArrayList<>();
        List<Trade> trades = new ArrayList<>();
        int decisionDays = 0;
        for (int i = 0; i < calendar.size(); i++) {
            LocalDate day = calendar.get(i);
            // 마지막 날은 정리만 하므로 신규 매수 판단을 하지 않음(다음 날 체결할 수 없으니까)
            DayResult r = engine.processDay(state, view, day, candidates, i < calendar.size() - 1);
            trades.addAll(r.trades());
            if (r.decisionDay()) decisionDays++;
            if (i == calendar.size() - 1) {
                // 마지막 날: 남은 보유를 종가로 정리해 모든 손익을 실현값으로 만듦
                trades.addAll(engine.liquidateAtClose(state, view, day));
                equity.add(new EquityPoint(day, state.cash, 0, state.cash, benchmark.get(day)));
            } else {
                equity.add(new EquityPoint(day, r.cash(), r.holdingsValue(), r.totalEquity(), benchmark.get(day)));
            }
        }
        return new BacktestResult(equity, trades, Metrics.compute(equity, trades, initialCash), decisionDays);
    }
}
