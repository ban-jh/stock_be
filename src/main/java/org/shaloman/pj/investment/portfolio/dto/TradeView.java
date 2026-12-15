package org.shaloman.pj.investment.portfolio.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 거래 한 건(화면 계약 Trade). reason: SIGNAL(자동 신호 매수), HOLDING_PERIOD, STOP_LOSS, TRAILING_STOP(최고가 대비 하락 매도), TAKE_PROFIT(목표 수익 매도), RANK_OUT(순위 밖 교체 매도), MANUAL, END_OF_TEST.
 * cost는 수수료 + 세금, amount는 수량 × 체결가입니다.
 */
public record TradeView(LocalDate tradeDate, String symbol, String displayName, String side, long quantity,
                        BigDecimal price, BigDecimal amount, BigDecimal cost, BigDecimal realizedProfit,
                        String reason, String rationale, boolean limitDownFlag, String source) {

    /** 엔진 사유 코드를 화면 코드로 바꿉니다. */
    public static String reasonCode(String engineReason) {
        return switch (engineReason) {
            case "ENTRY" -> "SIGNAL";
            case "HOLD_PERIOD" -> "HOLDING_PERIOD";
            default -> engineReason;
        };
    }
}
