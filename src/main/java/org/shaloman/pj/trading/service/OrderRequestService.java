package org.shaloman.pj.trading.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.investment.instrument.domain.Instrument;
import org.shaloman.pj.investment.instrument.mapper.InstrumentMapper;
import org.shaloman.pj.risk.ExecutionGuard;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.OrderRequest;
import org.shaloman.pj.trading.domain.PaperState;
import org.shaloman.pj.trading.mapper.TradingMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수동 주문 예약(화면 D4 ②). 진행 중인 PAPER 운용 계획의 가상 계좌에서 예약일 시가에 체결합니다.
 * 매수는 금액(수량 = 내림(금액 ÷ 체결가), 0주면 실패), 매도는 수량 또는 전량. 예약일 전까지만 취소할 수 있습니다.
 * <p>
 * 여기서는 예약을 저장만 합니다. 체결은 예약일 처리 때 {@link PaperRunService}가 엔진에 MANUAL 주문으로 넘겨서 합니다.
 */
@Service
public class OrderRequestService {
    /**
     * 예약 요청.
     *
     * @param idempotencyKey 화면이 만든 중복 방지 키
     * @param mode           PAPER만
     * @param scheduledDate  체결할 날(오늘 이후 거래일, 이미 처리한 날 이후)
     * @param instrumentId   투자 종목 ID(한국, 제외·중지 아님, 일봉 있음)
     * @param side           BUY 또는 SELL
     * @param amount         매수 금액(원). 매수에만
     * @param quantity       매도 수량. sellAll과 둘 중 하나만
     * @param sellAll        전량 매도. 빠지면(null) false로 봅니다(Jackson 3는 빠진 boolean 기본형을 400으로 거부하므로 Boolean으로 받음)
     * @param priceType      OPEN만(비우면 OPEN)
     */
    public record CreateOrderRequest(@NotBlank @Size(max = 100) String idempotencyKey, @NotBlank String mode,
                                     @NotNull LocalDate scheduledDate, @NotNull Long instrumentId, @NotBlank String side,
                                     @Positive BigDecimal amount, @Positive Long quantity, Boolean sellAll, String priceType) {
        /** 전량 매도 여부. 값이 없으면 false. */
        public boolean isSellAll() { return Boolean.TRUE.equals(sellAll); }
    }

    private final TradingMapper mapper;
    private final InstrumentMapper instruments;
    private final MarketCalendar calendar;
    private final SettingService settings;
    private final ExecutionGuard guard;
    private final JdbcTemplate jdbc;

    public OrderRequestService(TradingMapper mapper, InstrumentMapper instruments, MarketCalendar calendar,
                               SettingService settings, ExecutionGuard guard, JdbcTemplate jdbc) {
        this.mapper = mapper;
        this.instruments = instruments;
        this.calendar = calendar;
        this.settings = settings;
        this.guard = guard;
        this.jdbc = jdbc;
    }

    /** 최근 예약 200건. */
    public List<OrderRequest> list() { return mapper.findOrderRequests(200); }

    /**
     * 예약을 저장합니다. 검사 순서: 멱등 키 → 모드·가격 방식 → 전체 중지 → 진행 중 계획 → 종목 → 날짜 → 매수/매도 입력·금액 한도.
     *
     * @return 저장한 예약(같은 키로 이미 저장했으면 그 예약)
     * @throws IllegalArgumentException 입력 규칙 위반(400)
     * @throws ConflictException 전체 중지, 진행 계획 없음(409)
     */
    @Transactional
    public OrderRequest create(CreateOrderRequest r) {
        OrderRequest existing = mapper.findOrderRequestByKey(r.idempotencyKey());
        if (existing != null) return existing;
        if (!"PAPER".equals(r.mode())) throw new IllegalArgumentException("LIVE 주문은 10단계(실계좌 주문) 전까지 예약할 수 없습니다.");
        if (r.priceType() != null && !"OPEN".equals(r.priceType())) throw new IllegalArgumentException("가격 방식은 그날 시가(OPEN)만 지원합니다.");
        List<String> blocked = guard.checkManualOrder();
        if (!blocked.isEmpty()) throw new ConflictException(String.join("; ", blocked));
        InvestmentPlan plan = mapper.findOpenPlan("PAPER");
        if (plan == null) throw new ConflictException("진행 중인 PAPER 운용 계획이 없습니다. 수동 주문은 운용 계획의 가상 계좌에서 체결됩니다.");

        Instrument inst = instruments.findById(r.instrumentId());
        if (inst == null) throw new ResourceNotFoundException("종목을 찾을 수 없습니다.");
        if (!"KR".equals(inst.getMarketCode())) throw new IllegalArgumentException("PAPER 수동 주문은 한국 종목만 됩니다.");
        if ("EXCLUDE".equals(inst.getWatchState()) || !Boolean.TRUE.equals(inst.getEnabled())) throw new IllegalArgumentException("제외되었거나 사용하지 않는 종목입니다.");
        // 일봉이 없는 종목(ETF·우선주 등 수집 대상 밖)은 체결가를 알 수 없으므로 미리 거부
        Integer candles = jdbc.queryForObject("SELECT COUNT(*) FROM aim_daily_candle WHERE market_code='KR' AND symbol=? AND is_index=FALSE", Integer.class, inst.getSymbol());
        if (candles == null || candles == 0) throw new IllegalArgumentException("일봉 데이터가 없는 종목입니다(수집 대상: KOSPI·KOSDAQ 보통주).");

        LocalDate today = calendar.today();
        if (r.scheduledDate().isBefore(today)) throw new IllegalArgumentException("지난 날짜에는 예약할 수 없습니다.");
        if (!calendar.isTradingDay(r.scheduledDate())) throw new IllegalArgumentException("예약일이 휴장일(주말 또는 등록된 휴장일)입니다.");
        // 이미 처리한 날로 예약하면 영영 체결되지 않으므로 거부
        PaperState st = mapper.findState(plan.planId);
        if (st.lastProcessedDate != null && !r.scheduledDate().isAfter(st.lastProcessedDate))
            throw new IllegalArgumentException("이미 처리한 거래일(" + st.lastProcessedDate + ") 이후로 예약하세요.");

        OrderRequest o = new OrderRequest();
        o.idempotencyKey = r.idempotencyKey();
        o.mode = "PAPER";
        o.scheduledDate = r.scheduledDate();
        o.marketCode = "KR";
        o.symbol = inst.getSymbol();
        o.instrumentId = r.instrumentId();
        o.priceType = "OPEN";
        o.planId = plan.planId;
        if ("BUY".equals(r.side())) {
            if (r.amount() == null || r.quantity() != null || r.isSellAll()) throw new IllegalArgumentException("매수는 금액만 입력합니다.");
            BigDecimal max = settings.amount(SettingService.ORDER_MAX);
            if (max == null) throw new IllegalArgumentException("수동 매수 1건 최대 금액이 정해지지 않았습니다. 시스템 관리에서 먼저 정하세요.");
            if (r.amount().compareTo(max) > 0) throw new IllegalArgumentException("수동 매수 1건 최대 금액(" + max.toPlainString() + "원)을 넘습니다.");
            o.side = "BUY";
            o.amount = r.amount();
            o.sellAll = false;
        } else if ("SELL".equals(r.side())) {
            // 수량과 전량 중 정확히 하나만 골라야 함(둘 다 또는 둘 다 아님 → 거부)
            if (r.amount() != null || (r.isSellAll() == (r.quantity() != null))) throw new IllegalArgumentException("매도는 수량 또는 전량 중 하나만 고릅니다.");
            o.side = "SELL";
            o.quantity = r.isSellAll() ? null : r.quantity();
            o.sellAll = r.isSellAll();
        } else {
            throw new IllegalArgumentException("매수(BUY) 또는 매도(SELL)만 됩니다.");
        }
        try {
            mapper.insertOrderRequest(o);
        } catch (DuplicateKeyException e) {
            // 같은 키의 동시 요청: 먼저 저장된 예약을 돌려줌
            return mapper.findOrderRequestByKey(r.idempotencyKey());
        }
        return mapper.findOrderRequest(o.requestId);
    }

    /**
     * 예약을 취소합니다. 예약일 당일부터는 그날 처리될 수 있으므로 취소할 수 없습니다.
     *
     * @throws ConflictException 대기 상태가 아니거나 예약일이 오늘 이전일 때
     */
    @Transactional
    public OrderRequest cancel(long requestId) {
        OrderRequest o = mapper.findOrderRequest(requestId);
        if (o == null) throw new ResourceNotFoundException("주문 예약을 찾을 수 없습니다.");
        if (!"SCHEDULED".equals(o.status)) throw new ConflictException("예약 상태인 주문만 취소할 수 있습니다.");
        if (!o.scheduledDate.isAfter(calendar.today())) throw new ConflictException("예약일 전까지만 취소할 수 있습니다.");
        mapper.updateOrderRequest(requestId, "CANCELLED", "사용자 취소", null);
        return mapper.findOrderRequest(requestId);
    }
}
