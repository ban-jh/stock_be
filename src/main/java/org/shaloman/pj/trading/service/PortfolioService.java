package org.shaloman.pj.trading.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.engine.StrategyConfig;
import org.shaloman.pj.engine.StrategyConfigValidator;
import org.shaloman.pj.investment.portfolio.dto.EquityPointView;
import org.shaloman.pj.investment.portfolio.dto.TradeView;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.PaperPosition;
import org.shaloman.pj.trading.domain.PaperState;
import org.shaloman.pj.trading.mapper.TradingMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * 포트폴리오 조회(화면 D1·D3). PAPER는 진행 중이거나 가장 최근 운용 계획의 가상 계좌를 보여 줍니다.
 * LIVE는 10단계 전이라 404(화면은 "서버 기능 준비 전")입니다. 현재가는 저장된 마지막 일봉 종가입니다.
 * 손익 정의: 평가손익 = (현재가 − 평균단가) × 수량, 실현손익 = 매도 금액 − 매수 원가 − 수수료 − 세금, 총손익 = 총자산 − 투입 원금.
 * <p>
 * 모든 값은 DB에 저장된 PAPER 기록으로 계산하며, 기록이 없으면 null(화면은 "—")로 둡니다. 임의 값을 채우지 않습니다.
 * 금액은 원 단위 반올림, 비율은 소수 6자리입니다.
 */
@Service
public class PortfolioService {
    private final TradingMapper mapper;
    private final StrategyMapper strategies;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public PortfolioService(TradingMapper mapper, StrategyMapper strategies, JdbcTemplate jdbc, JsonMapper json) {
        this.mapper = mapper;
        this.strategies = strategies;
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * 투자 현황 요약(화면 계약 PortfolioSummary).
     * 오늘 손익 = 마지막 날 총자산 − 그 전날 총자산, 비교 지수 수익률 = 첫날 대비 마지막 날 KOSPI.
     */
    public Map<String, Object> summary(String mode) {
        InvestmentPlan plan = plan(mode);
        PaperState st = mapper.findState(plan.planId);
        List<Map<String, Object>> holdings = holdings(mode);
        BigDecimal holdingsValue = BigDecimal.ZERO, evaluation = BigDecimal.ZERO;
        for (Map<String, Object> h : holdings) {
            holdingsValue = holdingsValue.add((BigDecimal) h.get("marketValue"));
            evaluation = evaluation.add((BigDecimal) h.get("evaluationProfit"));
        }
        BigDecimal total = st.cash.add(holdingsValue);
        Map<String, Object> totals = mapper.fillTotals(plan.planId);
        List<Map<String, Object>> lastTwo = mapper.lastTwoEquity(plan.planId);
        Map<String, Object> first = mapper.firstEquity(plan.planId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", mode);
        out.put("planId", plan.planId);
        out.put("planStatus", plan.status);
        out.put("strategyCode", plan.strategyCode);
        out.put("strategyVersion", plan.strategyVersion);
        out.put("asOf", st.lastProcessedDate);
        out.put("totalAssets", scale(total));
        out.put("investedPrincipal", scale(plan.investmentAmount));
        out.put("cashBalance", scale(st.cash));
        out.put("evaluationProfit", scale(evaluation));
        out.put("realizedProfit", scale(new BigDecimal(totals.get("realized").toString())));
        out.put("totalProfit", scale(total.subtract(plan.investmentAmount)));
        out.put("totalProfitRate", rate(total.subtract(plan.investmentAmount), plan.investmentAmount));
        out.put("todayProfit", lastTwo.size() == 2 ? scale(dec(lastTwo.get(0).get("totalEquity")).subtract(dec(lastTwo.get(1).get("totalEquity")))) : null);
        out.put("feesAndTaxes", scale(new BigDecimal(totals.get("costs").toString())));
        BigDecimal b0 = first == null ? null : dec(first.get("benchmark"));
        BigDecimal b1 = lastTwo.isEmpty() ? null : dec(lastTwo.get(0).get("benchmark"));
        out.put("benchmarkReturnRate", b0 != null && b1 != null && b0.signum() > 0 ? rate(b1.subtract(b0), b0) : null);
        return out;
    }

    /**
     * 보유 종목(화면 계약 Holding). 현재가 = 저장된 마지막 일봉 종가(priceDate에 날짜), 일봉이 없으면 평균단가.
     * 비중 = 평가액 ÷ (현금 + 전체 평가액), 손절가 = 평균단가 × (1 − 손절%).
     * 계속 보유 상태(S4)이면 매수 후 최고가 × (1 − trailingStopPct%)와 비교해 높은 쪽(먼저 닿는 값)을 보여 줍니다.
     */
    public List<Map<String, Object>> holdings(String mode) {
        InvestmentPlan plan = plan(mode);
        PaperState st = mapper.findState(plan.planId);
        StrategyConfig.Exit exit = exitRule(plan);
        List<PaperPosition> positions = mapper.findPositions(plan.planId);
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal total = st.cash;
        for (PaperPosition p : positions) {
            Map<String, Object> last = lastClose(p.symbol);
            BigDecimal price = last == null ? p.entryPrice : dec(last.get("close"));
            BigDecimal value = price.multiply(BigDecimal.valueOf(p.quantity));
            total = total.add(value);
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("symbol", p.symbol);
            h.put("displayName", last == null ? p.symbol : last.get("name"));
            h.put("quantity", p.quantity);
            h.put("averagePrice", p.entryPrice.setScale(2, RoundingMode.HALF_UP));
            h.put("currentPrice", price.setScale(2, RoundingMode.HALF_UP));
            h.put("priceDate", last == null ? null : toDate(last.get("tradeDate")));  // java.sql.Date → LocalDate(YYYY-MM-DD)
            h.put("marketValue", scale(value));
            BigDecimal profit = price.subtract(p.entryPrice).multiply(BigDecimal.valueOf(p.quantity));
            h.put("evaluationProfit", scale(profit));
            h.put("evaluationProfitRate", rate(price.subtract(p.entryPrice), p.entryPrice));
            h.put("boughtOn", p.entryDate);
            h.put("stopPrice", stopPrice(p, exit));
            h.put("source", "SYSTEM");
            rows.add(h);
        }
        // 비중은 전체 합계를 안 뒤에 계산
        for (Map<String, Object> h : rows) h.put("weight", rate((BigDecimal) h.get("marketValue"), total));
        return rows;
    }

    /** 일별 자산 곡선. from/to를 비우면 전체. */
    public List<EquityPointView> equity(String mode, LocalDate from, LocalDate to) {
        return mapper.findEquity(plan(mode).planId, from, to);
    }

    /** 체결 내역(화면 계약 Trade). 금액 = 가격 × 수량, 비용 = 수수료 + 세금. */
    public List<TradeView> trades(String mode, LocalDate from, LocalDate to) {
        List<TradeView> out = new ArrayList<>();
        for (Map<String, Object> m : mapper.findFills(plan(mode).planId, from, to)) {
            BigDecimal qty = dec(m.get("quantity"));
            BigDecimal price = dec(m.get("price"));
            Object flag = m.get("limitDownFlag");
            out.add(new TradeView(toDate(m.get("tradeDate")), (String) m.get("symbol"), (String) m.get("displayName"), (String) m.get("side"),
                    qty.longValue(), price, price.multiply(qty).setScale(0, RoundingMode.HALF_UP), dec(m.get("commission")).add(dec(m.get("tax"))),
                    dec(m.get("realizedPnl")), TradeView.reasonCode((String) m.get("reason")), (String) m.get("rationale"),
                    flag instanceof Boolean b ? b : flag instanceof Number n && n.intValue() != 0, "SYSTEM"));
        }
        return out;
    }

    /**
     * 조회할 계획: PAPER의 가장 최근 계획(진행 중이든 끝났든).
     *
     * @throws ResourceNotFoundException LIVE(아직 없음)
     * @throws NoPlanException PAPER 계획이 하나도 없을 때(409)
     */
    private InvestmentPlan plan(String mode) {
        if ("LIVE".equals(mode)) throw new ResourceNotFoundException("LIVE 손익은 10단계(실계좌 주문)에서 생깁니다.");
        if (!"PAPER".equals(mode)) throw new IllegalArgumentException("mode는 PAPER 또는 LIVE입니다.");
        InvestmentPlan p = mapper.findLatestPlan("PAPER");
        if (p == null) throw new NoPlanException();
        return p;
    }

    /** PAPER 운용 계획이 하나도 없을 때. 화면은 "운용 계획을 먼저 만드세요"를 보여 줍니다. */
    public static class NoPlanException extends org.shaloman.pj.common.exception.ConflictException {
        public NoPlanException() { super("PAPER 운용 계획이 아직 없습니다. 매매 예약에서 운용 계획을 먼저 만드세요."); }
    }

    /** 지금 적용 중인 매도 기준가(원, 정수 반올림). 손절·최고가 대비 하락을 모두 쓰지 않으면 null. 계산은 엔진의 checkStops와 같습니다. */
    private static BigDecimal stopPrice(PaperPosition p, StrategyConfig.Exit exit) {
        if (exit == null) return null;
        double loss = exit.stopLossPct() > 0 ? p.entryPrice.doubleValue() * (1 - exit.stopLossPct() / 100) : 0;
        double trail = p.trailingActive && p.peakPrice != null && exit.trailingStopPct() > 0
                ? p.peakPrice.doubleValue() * (1 - exit.trailingStopPct() / 100) : 0;
        double price = Math.max(loss, trail);
        return price <= 0 ? null : BigDecimal.valueOf(price).setScale(0, RoundingMode.HALF_UP);
    }

    /** 계획 전략의 매도 규칙. 전략을 읽을 수 없으면 null(손절가 칸을 비움, 조회 화면은 계속 보여 줌). */
    private StrategyConfig.Exit exitRule(InvestmentPlan plan) {
        StrategyVersion v = strategies.findByCodeAndVersion(plan.strategyCode, plan.strategyVersion);
        if (v == null) return null;
        try {
            StrategyConfig c = StrategyConfigValidator.parse(json.readTree(v.getConfigJson()));
            return c.exit();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 종목의 저장된 마지막 일봉 종가·날짜·종목명. 없으면 null. */
    private Map<String, Object> lastClose(String symbol) {
        List<Map<String, Object>> r = jdbc.queryForList("SELECT c.close_price AS close, c.trade_date AS tradeDate, COALESCE(m.display_name,c.symbol) AS name"
                + " FROM aim_daily_candle c LEFT JOIN aim_stock_master m ON m.market_code='KR' AND m.symbol=c.symbol"
                + " WHERE c.market_code='KR' AND c.symbol=? AND c.is_index=FALSE ORDER BY c.trade_date DESC LIMIT 1", symbol);
        return r.isEmpty() ? null : r.get(0);
    }

    /** DB 값(BigDecimal·Long·문자열 등)을 BigDecimal로. null은 null. */
    private static BigDecimal dec(Object o) { return o == null ? null : o instanceof BigDecimal b ? b : new BigDecimal(o.toString()); }

    /** 원 단위 반올림. */
    private static BigDecimal scale(BigDecimal v) { return v.setScale(0, RoundingMode.HALF_UP); }

    /** 비율 = part ÷ whole(소수 6자리). 분모가 0이거나 없으면 null. */
    private static BigDecimal rate(BigDecimal part, BigDecimal whole) {
        return whole == null || whole.signum() == 0 ? null : part.divide(whole, 6, RoundingMode.HALF_UP);
    }

    /** JDBC 날짜 타입을 LocalDate로. */
    private static LocalDate toDate(Object o) {
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(o.toString().substring(0, 10));
    }
}
