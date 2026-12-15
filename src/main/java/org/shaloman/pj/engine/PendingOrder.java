package org.shaloman.pj.engine;

import java.time.LocalDate;

/**
 * 판단일 종가 뒤에 정해서 다음 거래일 시가에 체결할 주문입니다.
 * 종가를 본 뒤 같은 종가로 사는 것은 실제로 불가능하므로(미래 정보 사용) 항상 다음 날 시가로 체결합니다.
 *
 * <ul>
 *   <li>BUY: budget(원) 안에서 정수 주식 수로 체결합니다. 수량은 체결 시점 가격으로 계산합니다.</li>
 *   <li>SELL: quantity가 0이면 보유 전량, 아니면 그 수량(보유보다 많으면 보유 전량)입니다.</li>
 *   <li>MANUAL 매수는 이미 보유한 종목이면 수량을 더하고 평균단가를 다시 계산합니다.</li>
 * </ul>
 *
 * @param symbol    종목코드
 * @param side      BUY 또는 SELL
 * @param budget    매수 예산(원). 매도는 0
 * @param quantity  매도 수량. 0이면 전량. 매수는 0
 * @param reason    ENTRY(매수 신호), HOLD_PERIOD(보유 기간 만료), RANK_OUT(순위 밖 교체 매도), MANUAL(사용자 수동 예약)
 * @param decidedOn 주문을 정한 날(판단일). 수동 주문은 예약일
 * @param rationale 사람이 읽는 판단 근거(신호 값, 순위 등)
 * @param ref       저장소의 주문·예약 ID(문자열). 엔진은 쓰지 않고 그대로 돌려줍니다
 */
public record PendingOrder(String symbol, String side, double budget, long quantity, String reason, LocalDate decidedOn,
                           String rationale, String ref) {

    /** 예산 안에서 살 매수 주문을 만듭니다. */
    public static PendingOrder buy(String symbol, double budget, String reason, LocalDate decidedOn, String rationale) {
        return new PendingOrder(symbol, "BUY", budget, 0, reason, decidedOn, rationale, null);
    }

    /** 보유 전량 매도 주문을 만듭니다. */
    public static PendingOrder sellAll(String symbol, String reason, LocalDate decidedOn, String rationale) {
        return new PendingOrder(symbol, "SELL", 0, 0, reason, decidedOn, rationale, null);
    }

    /** 저장소 ID만 바꾼 사본을 돌려줍니다(DB에 저장한 뒤 ID를 붙일 때). */
    public PendingOrder withRef(String newRef) {
        return new PendingOrder(symbol, side, budget, quantity, reason, decidedOn, rationale, newRef);
    }
}
