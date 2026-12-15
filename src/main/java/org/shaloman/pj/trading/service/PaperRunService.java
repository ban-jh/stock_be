package org.shaloman.pj.trading.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.engine.DayResult;
import org.shaloman.pj.engine.EngineState;
import org.shaloman.pj.engine.MarketDataView;
import org.shaloman.pj.engine.OrderOutcome;
import org.shaloman.pj.engine.PendingOrder;
import org.shaloman.pj.engine.Position;
import org.shaloman.pj.engine.StrategyConfig;
import org.shaloman.pj.engine.StrategyConfigValidator;
import org.shaloman.pj.engine.StrategyEngine;
import org.shaloman.pj.engine.Trade;
import org.shaloman.pj.investment.execution.domain.ExecutionRecord;
import org.shaloman.pj.investment.execution.mapper.ExecutionMapper;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.marketdata.service.EngineDataLoader;
import org.shaloman.pj.risk.ExecutionGuard;
import org.shaloman.pj.risk.GuardResult;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.OrderRequest;
import org.shaloman.pj.trading.domain.PaperPosition;
import org.shaloman.pj.trading.domain.PaperState;
import org.shaloman.pj.trading.mapper.TradingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * PAPER 실행 유스케이스. 매일 일정과 화면의 "지금 실행" 버튼이 같은 {@link #run}을 씁니다.
 * <p>순서(docs/00-development-workflow.md 5절): PAPER 모드·실행 사용·전체 중지·AI 한도 → 장 마감·시세 신선도 →
 * 전략 버전·허용 종목·투자·현금 한도 → 중복 실행 방지(멱등 키, 잠금) → 판단 근거·시세 날짜·전략 버전·결과 저장.</p>
 * <p>판단은 일봉 확정(KST 20:30) 뒤 그날 종가로 하고, 주문은 다음 거래일 시가에 체결합니다(백테스트와 같은 엔진).
 * 아직 처리하지 않은 거래일이 여러 날이면 날짜 순서대로 하루씩 처리하고, 하루 처리는 한 트랜잭션입니다.</p>
 * <p>결과는 모두 가상 계좌(PAPER) 기록이며 실제 주문을 내지 않습니다. 실행마다 {@code aim_execution}에 한 행을 남기고,
 * summary_json에 검사 결과·날짜별 판단 근거·새 주문을 저장합니다.</p>
 * <p>주문 참조(ref) 규칙: 엔진 주문은 "ORD-{aim_paper_order.order_id}", 수동 예약은 "REQ-{aim_order_request.request_id}".
 * 엔진이 처리 결과를 돌려주면 이 ref로 어느 행의 상태를 바꿀지 찾습니다.</p>
 */
@Service
public class PaperRunService {
    private static final Logger log = LoggerFactory.getLogger(PaperRunService.class);
    private static final String MODE = "PAPER";

    /** 이 서버 안에서 PAPER 실행을 한 번에 하나만 하도록 막는 잠금(일정과 버튼이 동시에 눌려도). */
    private final ReentrantLock lock = new ReentrantLock();
    private final ExecutionMapper executions;
    private final TradingMapper trading;
    private final StrategyMapper strategies;
    private final EngineDataLoader data;
    private final ExecutionGuard guard;
    private final MarketCalendar calendar;
    private final SettingService settings;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;

    public PaperRunService(ExecutionMapper executions, TradingMapper trading, StrategyMapper strategies, EngineDataLoader data,
                           ExecutionGuard guard, MarketCalendar calendar, SettingService settings, JdbcTemplate jdbc,
                           TransactionTemplate tx, JsonMapper json) {
        this.executions = executions;
        this.trading = trading;
        this.strategies = strategies;
        this.data = data;
        this.guard = guard;
        this.calendar = calendar;
        this.settings = settings;
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    /** 실행 중인지(일정이 겹치지 않게 확인용). */
    public boolean running() { return lock.isLocked(); }

    /**
     * PAPER 실행 한 번. 밀린 거래일을 모두 처리하고 실행 기록을 돌려줍니다.
     * 검사에 걸려 멈춘 경우도 예외가 아니라 status STOPPED와 사유가 담긴 기록으로 돌려줍니다(화면이 이유를 보여 주도록).
     *
     * @param trigger SCHEDULED 또는 MANUAL
     * @param idempotencyKey 같은 키로 다시 요청하면 처음 결과를 그대로 돌려줍니다.
     * @return 실행 기록(status COMPLETED, STOPPED, FAILED)
     * @throws ConflictException 다른 실행이 진행 중일 때(409)
     */
    public ExecutionRecord run(String trigger, String idempotencyKey) {
        if (!lock.tryLock()) throw new ConflictException("PAPER 실행이 이미 진행 중입니다.");
        try {
            // 중복 실행 방지 ①: 같은 키로 이미 실행했으면 그 결과
            ExecutionRecord existing = executions.findByKey(idempotencyKey);
            if (existing != null) return existing;
            String id = UUID.randomUUID().toString();
            try {
                executions.insert(id, idempotencyKey, trigger);
            } catch (DuplicateKeyException e) {
                // 중복 실행 방지 ②: DB UNIQUE 제약(다른 서버 프로세스와 경합해도 하나만 기록)
                return executions.findByKey(idempotencyKey);
            }
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("mode", MODE);
            InvestmentPlan plan = null;
            try {
                // 1~4단계 검사: PAPER 모드, 실행 사용, 전체 중지, AI 한도
                GuardResult g = guard.check();
                summary.put("guard", g.reasons());
                if (g.blockAll()) return finish(id, "STOPPED", null, String.join("; ", g.reasons()), summary);
                plan = trading.findOpenPlan(MODE);
                if (plan == null) return finish(id, "STOPPED", null, "진행 중인 PAPER 운용 계획이 없습니다", summary);
                summary.put("planId", plan.planId);
                return process(id, plan, g, summary);
            } catch (RuntimeException e) {
                log.warn("PAPER 실행 실패 executionId={}", id, e);
                String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                return finish(id, "FAILED", plan, m.length() > 450 ? m.substring(0, 450) : m, summary);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 계획 하나를 처리합니다: 전략 설정 검증 → 처리할 거래일 계산·시세 신선도 확인 → 데이터 읽기 → 하루씩 처리.
     */
    private ExecutionRecord process(String id, InvestmentPlan plan, GuardResult g, Map<String, Object> summary) {
        StrategyVersion version = strategies.findByCodeAndVersion(plan.strategyCode, plan.strategyVersion);
        if (version == null) return finish(id, "FAILED", plan, "운용 계획의 전략 버전을 찾을 수 없습니다", summary);
        StrategyConfig config = StrategyConfigValidator.parse(json.readTree(version.getConfigJson()));
        summary.put("strategy", plan.strategyCode + " v" + plan.strategyVersion);

        // 처리 범위: 마지막 처리일 다음 날 ~ 일봉이 확정됐어야 하는 최근 거래일(종료일이 더 이르면 종료일)
        PaperState st = trading.findState(plan.planId);
        LocalDate expected = calendar.latestConfirmedTradingDay(calendar.now());
        LocalDate upTo = plan.endDate != null && plan.endDate.isBefore(expected) ? plan.endDate : expected;
        LocalDate from = st.lastProcessedDate == null ? plan.startDate : st.lastProcessedDate.plusDays(1);
        LocalDate latestIndex = latestIndexDate();
        summary.put("expectedLatestTradingDay", expected.toString());
        summary.put("latestCandleDate", latestIndex == null ? null : latestIndex.toString());
        // 시세 신선도: 저장된 최신 지수 일봉이 기대 거래일보다 오래됐으면 "시세 미수집"
        // (그래도 저장된 날까지는 처리하고, 처리할 날이 하나도 없을 때만 STOPPED로 남김)
        boolean stale = latestIndex == null || latestIndex.isBefore(expected);
        if (stale) summary.put("warning", "시세 미수집: 최신 일봉 " + latestIndex + ", 기대 거래일 " + expected);

        // 거래일 목록 = 범위 안의 KOSPI 지수 일봉 날짜(백테스트와 같은 달력)
        Map<LocalDate, Double> benchmark = from.isAfter(upTo) ? Map.of() : data.indexCloses(EngineDataLoader.BENCHMARK, from, upTo);
        List<LocalDate> days = new ArrayList<>(benchmark.keySet());
        if (days.isEmpty()) {
            if (plan.endDate != null && !expected.isBefore(plan.endDate) && st.lastProcessedDate != null) {
                endPlan(plan, "종료일 도달");
                return finish(id, "COMPLETED", plan, null, summary);
            }
            if (stale && !from.isAfter(expected)) return finish(id, "STOPPED", plan, (String) summary.get("warning"), summary);
            summary.put("message", "처리할 새 거래일이 없습니다(다음 판단은 다음 거래일 20:30 이후)");
            return finish(id, "COMPLETED", plan, null, summary);
        }

        // 매수 후보: 오늘 기준 상장 보통주(거래정지 제외) − 사용자가 제외·중지한 종목
        Map<String, String> candidates = data.commonStocks(true);
        for (String ex : excludedSymbols()) candidates.remove(ex);
        // 일봉을 읽을 종목: 후보 전체 + 지금 보유 중인 종목(후보에서 빠졌어도 평가·매도해야 하므로)
        Map<String, String> load = new LinkedHashMap<>(data.commonStocks(false));
        for (PaperPosition p : trading.findPositions(plan.planId)) load.putIfAbsent(p.symbol, p.exchangeCode);
        LocalDate dataFrom = data.tradingDaysBefore(days.get(0), config.warmupDays());
        MarketDataView view = new MarketDataView(data.series(load, dataFrom, days.get(days.size() - 1)),
                data.marketSeries(dataFrom, days.get(days.size() - 1)));
        List<String> candidateList = new ArrayList<>(candidates.keySet());

        EngineState state = restore(st, plan.planId);
        StrategyEngine engine = new StrategyEngine(config);
        List<Map<String, Object>> dayLogs = new ArrayList<>();
        summary.put("days", dayLogs);
        for (LocalDate day : days) {
            // 하루 = 한 트랜잭션. 중간에 실패하면 그날 기록은 모두 되돌리고, 이전 날까지는 저장된 채로 남음
            String stop = tx.execute(s -> processDay(id, plan, engine, state, view, day, candidateList, !g.blockEntries(),
                    benchmark.get(day), config, dayLogs));
            if (stop != null) {
                summary.put("planStopped", stop);
                break;
            }
        }
        return finish(id, "COMPLETED", plan, null, summary);
    }

    /**
     * 하루 처리(트랜잭션 안). 순서: 지난 예약 실패 처리 → 오늘 수동 예약을 엔진 주문으로 추가 → 엔진 하루 처리 →
     * 체결·주문 상태 저장 → 새 주문 저장 → 손실 한도·종료일 확인 → 계좌 상태·일별 자산 저장 → 계획 상태 변경.
     *
     * @return 계획을 멈춰야 하면 사유(이후 날짜는 처리하지 않음), 아니면 null
     */
    private String processDay(String executionId, InvestmentPlan plan, StrategyEngine engine, EngineState state, MarketDataView view,
                              LocalDate day, List<String> candidates, boolean entriesAllowed, Double benchmark,
                              StrategyConfig config, List<Map<String, Object>> logs) {
        Map<String, Object> dayLog = new LinkedHashMap<>();
        dayLog.put("date", day.toString());
        // 예약일이 오늘보다 앞인데 남아 있는 예약 = 그날 일봉이 없어 처리되지 못한 것 → 실패
        for (OrderRequest r : trading.findOverdueOrderRequests(plan.planId, day)) {
            trading.updateOrderRequest(r.requestId, "FAILED", "예약일(" + r.scheduledDate + ")에 거래일 일봉이 없음(휴장일 등)", null);
        }
        // 오늘 예약은 체결 직전에 다시 검사(예약 뒤 전체 중지·종목 제외·한도가 바뀌었을 수 있음)
        BigDecimal orderMax = settings.amount(SettingService.ORDER_MAX);
        for (OrderRequest r : trading.findDueOrderRequests(plan.planId, day)) {
            String bad = manualCheck(r, orderMax);
            if (bad != null) { trading.updateOrderRequest(r.requestId, "FAILED", bad, null); continue; }
            String ref = "REQ-" + r.requestId;
            state.pending.add("BUY".equals(r.side)
                    ? new PendingOrder(r.symbol, "BUY", r.amount.doubleValue(), 0, "MANUAL", day, "수동 주문 예약 #" + r.requestId, ref)
                    : new PendingOrder(r.symbol, "SELL", 0, Boolean.TRUE.equals(r.sellAll) ? 0 : r.quantity, "MANUAL", day, "수동 주문 예약 #" + r.requestId, ref));
        }
        // 종료일에는 새 매수를 정하지 않음(다음 날 체결할 수 없으므로)
        boolean lastDay = plan.endDate != null && !day.isBefore(plan.endDate);
        DayResult r = engine.processDay(state, view, day, candidates, entriesAllowed && !lastDay);

        // 체결 저장. 같은 내용의 체결이 둘일 수 있어 객체 자체(IdentityHashMap)로 체결 ID를 짝지음
        Map<Trade, Long> fillIds = new IdentityHashMap<>();
        for (Trade t : r.trades()) fillIds.put(t, insertFill(plan.planId, executionId, t));
        // 전날까지 정한 주문의 처리 결과를 원래 행(엔진 주문 또는 수동 예약)에 반영
        for (OrderOutcome o : r.outcomes()) {
            String ref = o.order().ref();
            if (ref == null) continue;
            Long fillId = o.trade() == null ? null : fillIds.get(o.trade());
            if (ref.startsWith("ORD-")) {
                trading.updatePaperOrder(Long.parseLong(ref.substring(4)), o.status(), o.reason());
            } else if (ref.startsWith("REQ-")) {
                long reqId = Long.parseLong(ref.substring(4));
                if ("FILLED".equals(o.status())) trading.updateOrderRequest(reqId, "EXECUTED", null, fillId);
                else trading.updateOrderRequest(reqId, "FAILED", o.reason(), null);
            }
        }
        // 수동 예약은 다음 날로 넘기지 않습니다(예약일에만 체결).
        state.pending.removeIf(p -> p.ref() != null && p.ref().startsWith("REQ-"));
        // 오늘 정한 새 주문을 저장하고, 대기 목록의 주문에 DB ID(ORD-…)를 붙임
        List<Map<String, Object>> newOrders = new ArrayList<>();
        for (PendingOrder o : r.newOrders()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("planId", plan.planId);
            row.put("executionId", executionId);
            row.put("symbol", o.symbol());
            row.put("side", o.side());
            row.put("budget", "BUY".equals(o.side()) ? money(o.budget(), 4) : null);
            row.put("reason", o.reason());
            row.put("rationale", cut(o.rationale(), 1000));
            row.put("decidedOn", o.decidedOn());
            row.put("source", "SYSTEM");
            trading.insertPaperOrder(row);
            long orderId = ((Number) row.get("orderId")).longValue();
            int i = state.pending.indexOf(o);
            if (i >= 0) state.pending.set(i, o.withRef("ORD-" + orderId));
            newOrders.add(Map.of("orderId", orderId, "symbol", o.symbol(), "side", o.side(), "rationale", String.valueOf(o.rationale())));
        }

        // 계획 상태 결정: 손실 한도(총자산 ≤ 투자금 × (1 − 한도)) → STOPPED, 종료일 → ENDED, 아니면 ACTIVE
        String stop = null;
        String nextStatus = "ACTIVE";
        if (plan.lossLimitRate != null) {
            double floor = plan.investmentAmount.doubleValue() * (1 - plan.lossLimitRate.doubleValue());
            if (r.totalEquity() <= floor) {
                stop = String.format("손실 한도 도달: 총자산 %,.0f원 ≤ %,.0f원", r.totalEquity(), floor);
                nextStatus = "STOPPED";
            }
        }
        if (stop == null && lastDay) { stop = "종료일 도달"; nextStatus = "ENDED"; }
        if (stop != null) state.pending.clear();  // 멈추면 대기 주문 버림(보유는 그대로 둠)
        saveState(plan.planId, state, day);
        Map<String, Object> eq = new LinkedHashMap<>();
        eq.put("planId", plan.planId);
        eq.put("tradeDate", day);
        eq.put("cash", money(r.cash(), 4));
        eq.put("holdingsValue", money(r.holdingsValue(), 4));
        eq.put("totalEquity", money(r.totalEquity(), 4));
        eq.put("benchmark", benchmark == null ? null : money(benchmark, 8));
        trading.insertEquity(eq);
        if (stop != null) {
            trading.cancelDecidedOrders(plan.planId, stop);
            trading.cancelPlanRequests(plan.planId, "운용 계획 " + ("ENDED".equals(nextStatus) ? "종료" : "중지") + ": " + stop);
        }
        if (!nextStatus.equals(plan.status)) {
            trading.updatePlanStatus(plan.planId, nextStatus, stop);
            plan.status = nextStatus;
        }

        dayLog.put("decisionDay", r.decisionDay());
        dayLog.put("decisions", r.decisions());
        dayLog.put("fills", r.trades().size());
        dayLog.put("newOrders", newOrders);
        dayLog.put("totalEquity", Math.round(r.totalEquity()));
        if (!entriesAllowed) dayLog.put("entriesBlocked", true);
        logs.add(dayLog);
        return stop;
    }

    /** 수동 예약 체결 직전 검사. 문제가 있으면 실패 사유, 없으면 null. */
    private String manualCheck(OrderRequest r, BigDecimal orderMax) {
        List<String> g = guard.checkManualOrder();
        if (!g.isEmpty()) return String.join("; ", g);
        Map<String, Object> inst = jdbc.queryForMap("SELECT watch_state, enabled FROM aim_instrument WHERE instrument_id=?", r.instrumentId);
        if ("EXCLUDE".equals(inst.get("watch_state")) || Boolean.FALSE.equals(inst.get("enabled"))) return "제외되었거나 사용하지 않는 종목";
        if ("BUY".equals(r.side) && (orderMax == null || r.amount.compareTo(orderMax) > 0)) return "수동 매수 1건 최대 금액을 넘거나 설정되지 않음";
        return null;
    }

    /** 체결 한 건 저장. 금액은 DB 자릿수에 맞춰 반올림. 새 체결 ID를 돌려줍니다. */
    private Long insertFill(long planId, String executionId, Trade t) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("planId", planId);
        row.put("executionId", executionId);
        row.put("symbol", t.symbol());
        row.put("side", t.side());
        row.put("tradeDate", t.tradeDate());
        row.put("quantity", t.quantity());
        row.put("price", money(t.price(), 8));
        row.put("commission", money(t.commission(), 4));
        row.put("tax", money(t.tax(), 4));
        row.put("realizedPnl", t.realizedPnl() == null ? null : money(t.realizedPnl(), 4));
        row.put("reason", t.reason());
        row.put("limitDownFlag", t.limitDownFlag());
        row.put("rationale", cut(t.note(), 1000));
        row.put("source", "SYSTEM");
        trading.insertFill(row);
        return ((Number) row.get("fillId")).longValue();
    }

    /** DB에 저장된 계좌 상태(현금·거래일 순번·보유·대기 주문)를 엔진 상태로 되살립니다. */
    private EngineState restore(PaperState st, long planId) {
        EngineState s = new EngineState(st.cash.doubleValue());
        s.dayIndex = st.dayIndex;
        for (PaperPosition p : trading.findPositions(planId)) {
            s.positions.put(p.symbol, new Position(p.symbol, p.exchangeCode, p.quantity, p.entryPrice.doubleValue(),
                    p.entryCost.doubleValue(), p.entryDate, p.entryDayIndex,
                    (p.peakPrice == null ? p.entryPrice : p.peakPrice).doubleValue(), p.trailingActive));
        }
        s.pending.addAll(json.readValue(st.pendingJson, new TypeReference<List<PendingOrder>>() {}));
        return s;
    }

    /**
     * 엔진 상태를 DB에 저장합니다. 보유는 모두 지운 뒤 다시 넣습니다(같은 트랜잭션이라 중간 상태가 보이지 않음).
     * 소수 자릿수(현금 4자리, 매수가 8자리)는 {@code PaperBacktestParityTest}가 백테스트와 결과가 같음을 확인한 값입니다.
     */
    private void saveState(long planId, EngineState s, LocalDate day) {
        PaperState st = new PaperState();
        st.planId = planId;
        st.cash = money(s.cash, 4);
        st.dayIndex = s.dayIndex;
        st.lastProcessedDate = day;
        st.pendingJson = json.writeValueAsString(s.pending);
        trading.updateState(st);
        trading.deletePositions(planId);
        if (!s.positions.isEmpty()) {
            List<PaperPosition> rows = new ArrayList<>();
            for (Position p : s.positions.values()) {
                PaperPosition r = new PaperPosition();
                r.planId = planId;
                r.symbol = p.symbol();
                r.exchangeCode = p.exchange();
                r.quantity = p.quantity();
                r.entryPrice = money(p.entryPrice(), 8);
                r.entryCost = money(p.entryCost(), 4);
                r.entryDate = p.entryDate();
                r.entryDayIndex = p.entryDayIndex();
                r.peakPrice = money(p.peakPrice(), 8);
                r.trailingActive = p.trailing();
                r.source = "SYSTEM";
                rows.add(r);
            }
            trading.insertPositions(rows);
        }
    }

    /** 처리할 날 없이 종료일이 지난 계획을 ENDED로 바꾸고 남은 주문·예약을 취소합니다. */
    private void endPlan(InvestmentPlan plan, String reason) {
        trading.updatePlanStatus(plan.planId, "ENDED", reason);
        trading.cancelDecidedOrders(plan.planId, reason);
        trading.cancelPlanRequests(plan.planId, "운용 계획 종료: " + reason);
    }

    /** 사용자가 투자 종목 화면에서 "제외"하거나 "중지"한 한국 종목. */
    private Set<String> excludedSymbols() {
        return new LinkedHashSet<>(jdbc.queryForList("SELECT symbol FROM aim_instrument WHERE market_code='KR' AND (watch_state='EXCLUDE' OR enabled=FALSE)", String.class));
    }

    /** 저장된 KOSPI 지수 일봉의 마지막 날짜(시세 신선도 기준). */
    public LocalDate latestIndexDate() {
        return jdbc.queryForObject("SELECT MAX(trade_date) FROM aim_daily_candle WHERE market_code='KR' AND symbol=? AND is_index=TRUE", LocalDate.class, EngineDataLoader.BENCHMARK);
    }

    /** 실행 기록을 끝냅니다(상태, 전략 버전, 중단 사유, 요약 JSON). */
    private ExecutionRecord finish(String id, String status, InvestmentPlan plan, String stopReason, Map<String, Object> summary) {
        executions.finish(id, status, plan == null ? null : plan.strategyCode, plan == null ? null : plan.strategyVersion,
                cut(stopReason, 500), json.writeValueAsString(summary));
        return executions.findById(id);
    }

    /** DB 컬럼 길이에 맞춰 자릅니다. */
    private static String cut(String s, int max) { return s == null || s.length() <= max ? s : s.substring(0, max); }

    /** double → BigDecimal(소수 scale자리 반올림). */
    private static BigDecimal money(double v, int scale) { return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP); }
}
