package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 전략 엔진의 하루 처리입니다. 백테스트({@link BacktestRunner})와 PAPER({@code PaperRunService})가 같은 코드를 쓰므로
 * 같은 데이터면 결과가 같습니다. DB·Spring을 모르는 순수 계산 클래스이며, 상태는 {@link EngineState}로 주고받습니다.
 * <p>
 * 하루 순서(장 마감 후 종가까지 확정된 일봉으로 처리):
 * <ol>
 *   <li>전날 정한 주문을 오늘 시가에 체결(매도 먼저, 그다음 매수). 오늘 거래가 없는 종목의 매수는 취소, 매도는 다음 거래일로 미룸</li>
 *   <li>보유 종목 손절 확인(S3, 저가 기준, 항상 손절을 먼저 가정)</li>
 *   <li>종가로 평가</li>
 *   <li>판단일이면 보유 기간 만료(S1) 매도와 신규 매수 주문을 정해 다음 거래일 시가 체결로 넘김</li>
 * </ol>
 * 손절을 시가 체결 뒤에 확인하는 것은, 일봉만으로는 장중 순서를 알 수 없어서 불리한 쪽(손절이 일어났다)으로 가정하기 위해서입니다.
 */
public final class StrategyEngine {
    /** 하한가 부근으로 볼 전일 대비 하락률. 손절 체결 표시용입니다. */
    static final double LIMIT_DOWN_NEAR = -0.29;

    private final StrategyConfig config;
    private final CostModel costs;
    private final FillModel fills;
    private final UniverseSelector universe;
    private final EntrySignal entry;
    private final PositionSizer sizer;

    /** @param config 검증을 통과한 전략 설정. 엔진 안의 모든 규칙 부품을 이 설정으로 만듭니다. */
    public StrategyEngine(StrategyConfig config) {
        this.config = config;
        this.costs = new CostModel(config.costs());
        this.fills = new FillModel(config.costs().slippageBps());
        this.universe = new UniverseSelector(config.universe());
        this.entry = new EntrySignal(config.entry());
        this.sizer = new PositionSizer(config.sizing());
    }

    public StrategyConfig config() { return config; }

    /**
     * 거래일 하루를 처리합니다. 거래일마다 날짜 순서대로 한 번씩만 불러야 합니다(같은 날 두 번 부르면 dayIndex가 어긋남).
     *
     * @param state      계좌 상태. 이 메서드가 직접 바꿉니다
     * @param view       시세 창. 이 메서드가 기준일을 day로 옮깁니다
     * @param day        처리할 거래일
     * @param candidates 오늘 매수 후보(보통주·상장 종목). PAPER는 오늘 거래정지 종목도 뺀 목록을 넘깁니다.
     * @param allowNewEntries false면 매수 판단을 하지 않습니다(전체 중지, 한도 초과 등). 매도·손절은 계속합니다.
     */
    public DayResult processDay(EngineState state, MarketDataView view, LocalDate day,
                                Collection<String> candidates, boolean allowNewEntries) {
        view.moveTo(day);   // 이후 판단은 day까지의 데이터만 볼 수 있음
        state.dayIndex++;   // 오늘의 거래일 순번
        List<Trade> trades = new ArrayList<>();
        List<String> decisions = new ArrayList<>();

        List<OrderOutcome> outcomes = new ArrayList<>();
        executePending(state, view, day, trades, outcomes);  // ① 전날 주문을 오늘 시가에 체결
        checkStops(state, view, day, trades);                // ② 장중 손절

        // ③ 종가 평가
        double holdings = holdingsValue(state, view);
        double equity = state.cash + holdings;

        // ④ 판단일(첫날부터 rebalanceEveryTradingDays 간격)이면 다음 날 주문을 정함
        boolean decisionDay = state.dayIndex % config.rebalanceEveryTradingDays() == 0;
        List<PendingOrder> newOrders = new ArrayList<>();
        if (decisionDay) {
            decide(state, view, day, candidates, allowNewEntries, equity, newOrders, decisions);
            state.pending.addAll(newOrders);
        }
        return new DayResult(day, state.cash, holdings, equity, trades, outcomes, newOrders, decisionDay, decisions);
    }

    /**
     * 기간 마지막 날 남은 보유를 종가(슬리피지 반영)로 판 것으로 정리합니다(백테스트 지표 계산용, reason END_OF_TEST).
     * 남은 대기 주문은 버립니다. PAPER에서는 쓰지 않습니다(계획이 끝나도 보유는 그대로 둠).
     */
    public List<Trade> liquidateAtClose(EngineState state, MarketDataView view, LocalDate day) {
        List<Trade> trades = new ArrayList<>();
        for (Position p : new ArrayList<>(state.positions.values())) {
            Optional<Double> close = view.lastClose(p.symbol());
            if (close.isEmpty()) continue;
            trades.add(sell(state, p, p.quantity(), day, fills.sellPrice(close.get()), "END_OF_TEST", false, null));
        }
        state.pending.clear();
        return trades;
    }

    /** 보유 평가액(원) = Σ 수량 × 기준일 이하 마지막 종가. 종가가 전혀 없으면 매수가로 평가합니다. */
    public double holdingsValue(EngineState state, MarketDataView view) {
        double v = 0;
        for (Position p : state.positions.values()) {
            v += p.quantity() * view.lastClose(p.symbol()).orElse(p.entryPrice());
        }
        return v;
    }

    /**
     * 전날까지 정한 주문을 오늘 시가로 체결합니다. 매도를 먼저 처리해 그 대금으로 매수할 수 있게 합니다.
     * <ul>
     *   <li>매도: 보유가 없으면 취소, 오늘 거래가 없으면 다음 거래일로 이월(carry), 아니면 시가 체결</li>
     *   <li>매수: 이미 보유 중이면 취소(수동 주문은 합산), 오늘 거래가 없으면 취소, 0주면 취소</li>
     * </ul>
     */
    private void executePending(EngineState state, MarketDataView view, LocalDate day, List<Trade> trades, List<OrderOutcome> outcomes) {
        List<PendingOrder> carry = new ArrayList<>();  // 다음 거래일로 넘길 매도
        for (PendingOrder o : state.pending) {
            if (!"SELL".equals(o.side())) continue;
            Position p = state.positions.get(o.symbol());
            if (p == null) { outcomes.add(new OrderOutcome(o, "CANCELLED", null, "보유하지 않은 종목")); continue; }
            Optional<Bar> bar = view.today(o.symbol());
            if (bar.isEmpty()) { carry.add(o); outcomes.add(new OrderOutcome(o, "CARRIED", null, "체결일 거래 없음")); continue; }
            long qty = o.quantity() <= 0 ? p.quantity() : Math.min(o.quantity(), p.quantity());  // 0이면 전량
            Trade t = sell(state, p, qty, day, fills.sellPrice(bar.get().open()), o.reason(), false, o.rationale());
            trades.add(t);
            outcomes.add(new OrderOutcome(o, "FILLED", t, null));
        }
        for (PendingOrder o : state.pending) {
            if (!"BUY".equals(o.side())) continue;
            boolean manual = "MANUAL".equals(o.reason());
            Position held = state.positions.get(o.symbol());
            if (held != null && !manual) { outcomes.add(new OrderOutcome(o, "CANCELLED", null, "이미 보유 중")); continue; }
            Optional<Bar> bar = view.today(o.symbol());
            if (bar.isEmpty()) { outcomes.add(new OrderOutcome(o, "CANCELLED", null, "체결일 거래 없음")); continue; }
            double price = fills.buyPrice(bar.get().open());
            double budget = Math.min(o.budget(), state.cash);  // 현금보다 많이 살 수 없음(외상 없음)
            // 수수료까지 낼 수 있는 최대 정수 주식 수: 내림(예산 ÷ (가격 × (1 + 수수료율)))
            long qty = (long) Math.floor(budget / (price * (1 + costs.commissionRate())));
            if (qty <= 0) { outcomes.add(new OrderOutcome(o, "CANCELLED", null, "금액이 1주 가격보다 작음(0주)")); continue; }
            double amount = qty * price;
            double commission = costs.commission(amount);
            state.cash -= amount + commission;
            // 새 종목이면 새 보유, 수동 추가 매수면 수량 합산 + 평균단가 재계산(첫 매수일·보유 기간 기준은 유지)
            Position merged = held == null
                    ? new Position(o.symbol(), view.exchange(o.symbol()), qty, price, amount + commission, day, state.dayIndex)
                    : new Position(o.symbol(), held.exchange(), held.quantity() + qty,
                        (held.entryPrice() * held.quantity() + price * qty) / (held.quantity() + qty),
                        held.entryCost() + amount + commission, held.entryDate(), held.entryDayIndex());
            state.positions.put(o.symbol(), merged);
            Trade t = new Trade(o.symbol(), "BUY", day, qty, price, commission, 0, manual ? "MANUAL" : "ENTRY", false, null, o.rationale());
            trades.add(t);
            outcomes.add(new OrderOutcome(o, "FILLED", t, null));
        }
        state.pending.clear();
        state.pending.addAll(carry);
    }

    /**
     * S3 손절: 오늘 저가가 손절가(매수가 × (1 − 손절%)) 이하이면 판 것으로 봅니다(체결가는 {@link FillModel#stopFill}).
     * 손절한 종목에 걸려 있던 매도 대기 주문은 지웁니다(이미 팔았으므로).
     */
    private void checkStops(EngineState state, MarketDataView view, LocalDate day, List<Trade> trades) {
        if (config.exit().stopLossPct() <= 0) return;  // 0 = 손절 사용 안 함
        for (Position p : new ArrayList<>(state.positions.values())) {
            Optional<Bar> bar = view.today(p.symbol());
            if (bar.isEmpty()) continue;
            double stopPrice = p.entryPrice() * (1 - config.exit().stopLossPct() / 100.0);
            double fill = fills.stopFill(bar.get(), stopPrice);
            if (Double.isNaN(fill)) continue;
            // 하한가 부근 표시: 오늘 종가가 어제 종가 대비 −29% 이하면 실제로는 팔리지 않았을 수 있음
            Bar[] two = view.window(p.symbol(), 2);
            boolean limitDown = two != null && two[1].close() / two[0].close() - 1 <= LIMIT_DOWN_NEAR;
            state.pending.removeIf(o -> o.symbol().equals(p.symbol()) && "SELL".equals(o.side()));
            trades.add(sell(state, p, p.quantity(), day, fill, "STOP_LOSS", limitDown,
                    String.format(Locale.ROOT, "손절가 %.0f (매수가 %.0f × (1 − %.1f%%))", stopPrice, p.entryPrice(), config.exit().stopLossPct())));
        }
    }

    /**
     * qty만큼 팝니다. 현금에 (매도 금액 − 수수료 − 세금)을 더합니다.
     * 일부만 팔면 매수 원가(entryCost)도 같은 비율로 나눠 실현손익을 계산하고, 남은 보유의 원가를 줄입니다.
     */
    private Trade sell(EngineState state, Position p, long qty, LocalDate day, double price, String reason, boolean limitDown, String rationale) {
        double amount = qty * price;
        double commission = costs.commission(amount);
        double tax = costs.sellTax(amount, p.exchange());
        state.cash += amount - commission - tax;
        double costPart = p.entryCost() * qty / p.quantity();
        if (qty >= p.quantity()) state.positions.remove(p.symbol());
        else state.positions.put(p.symbol(), new Position(p.symbol(), p.exchange(), p.quantity() - qty, p.entryPrice(),
                p.entryCost() - costPart, p.entryDate(), p.entryDayIndex()));
        double pnl = amount - commission - tax - costPart;
        return new Trade(p.symbol(), "SELL", day, qty, price, commission, tax, reason, limitDown, pnl, rationale);
    }

    /**
     * 판단일의 결정: ① 보유 기간 만료 종목 매도 ② 빈자리만큼 신규 매수. 정한 주문은 다음 거래일 시가에 체결합니다.
     *
     * @param equity 오늘 종가 기준 총자산(원)
     * @param orders 정한 주문을 담을 목록(출력)
     * @param decisions 판단 근거 문장을 담을 목록(출력)
     */
    private void decide(EngineState state, MarketDataView view, LocalDate day, Collection<String> candidates,
                        boolean allowNewEntries, double equity, List<PendingOrder> orders, List<String> decisions) {
        // 이미 매도 대기 중인 종목(이월된 매도 등)은 다시 매도 주문을 만들지 않음
        Set<String> selling = new HashSet<>();
        for (PendingOrder o : state.pending) if ("SELL".equals(o.side())) selling.add(o.symbol());
        double sellingValue = 0;
        // S1 보유 기간: 첫 매수 후 holdTradingDays 거래일 이상 지난 종목은 전량 매도
        for (Position p : state.positions.values()) {
            if (selling.contains(p.symbol())) continue;
            if (state.dayIndex - p.entryDayIndex() >= config.exit().holdTradingDays()) {
                orders.add(PendingOrder.sellAll(p.symbol(), "HOLD_PERIOD", day,
                        "보유 " + (state.dayIndex - p.entryDayIndex()) + "거래일"));
                selling.add(p.symbol());
            }
        }
        // 팔 종목의 오늘 종가 평가액. 매수 예산에 미리 포함하기 위해 계산
        for (Position p : state.positions.values()) {
            if (selling.contains(p.symbol())) sellingValue += p.quantity() * view.lastClose(p.symbol()).orElse(p.entryPrice());
        }
        // 전체 중지·AI 한도 초과 등: 매도는 위에서 이미 정했고 신규 매수만 멈춤
        if (!allowNewEntries) {
            decisions.add("신규 매수 판단 생략(실행 조건 미충족)");
            return;
        }
        // 빈자리 = 최대 보유 종목 수 − 매도 후에도 남을 종목 수
        int kept = state.positions.size() - selling.size();
        int slots = config.sizing().maxPositions() - kept;
        if (slots <= 0) { decisions.add("빈자리 없음"); return; }

        // 후보 고르기 → 신호 → 이미 보유한 종목을 빼고 순위대로 빈자리만큼 선택
        List<UniverseSelector.Pick> picks = universe.select(view, candidates);
        Map<String, Double> vol = new HashMap<>();
        for (UniverseSelector.Pick p : picks) vol.put(p.symbol(), p.volatility());
        List<EntrySignal.Signal> signals = entry.signals(view, picks);
        List<String> chosen = new ArrayList<>();
        Map<String, String> why = new HashMap<>();
        for (EntrySignal.Signal s : signals) {
            if (state.positions.containsKey(s.symbol())) continue;
            chosen.add(s.symbol());
            why.put(s.symbol(), s.rationale());
            if (chosen.size() >= slots) break;
        }
        decisions.add(String.format(Locale.ROOT, "후보 %d, 유니버스 %d, 신호 %d, 매수 %d",
                candidates.size(), picks.size(), signals.size(), chosen.size()));
        if (chosen.isEmpty()) return;

        // 매도 대금은 다음 날 시가에 들어오므로 오늘 종가로 추정합니다(비용은 체결 때 실제로 차감).
        double cashAfterSells = state.cash + sellingValue;
        double keepCash = equity * config.sizing().minimumCashRatio();  // 항상 남길 현금
        double budget = cashAfterSells - keepCash;
        Map<String, Double> amounts = sizer.allocate(chosen, vol, budget, equity);
        for (Map.Entry<String, Double> e : amounts.entrySet()) {
            orders.add(PendingOrder.buy(e.getKey(), e.getValue(), "ENTRY", day,
                    why.get(e.getKey()) + String.format(Locale.ROOT, ", 변동성 %.2f%%", vol.get(e.getKey()) * 100)));
        }
    }
}
