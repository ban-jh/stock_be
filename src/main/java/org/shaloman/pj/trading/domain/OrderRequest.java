package org.shaloman.pj.trading.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 수동 주문 예약({@code aim_order_request} 한 행, 화면 계약 OrderRequest).
 * 사용자가 날짜·종목·금액을 정해 두면, 예약일 시가에 진행 중인 PAPER 계획의 가상 계좌에서 체결합니다.
 */
public class OrderRequest {
    /** 예약 ID(DB 자동 번호). */
    public Long requestId;
    /** 중복 저장 방지 키. */
    public String idempotencyKey;
    /** PAPER만. */
    public String mode;
    /** 체결할 날(거래일). */
    public LocalDate scheduledDate;
    /** 시장(KR)·종목코드·종목명(조회 시 종목 테이블에서 붙임). */
    public String marketCode;
    public String symbol;
    public String displayName;
    /** 투자 종목({@code aim_instrument}) ID. */
    public Long instrumentId;
    /** BUY 또는 SELL. */
    public String side;
    /** 매수 금액(원). 이 금액 안에서 정수 주식 수로 삼. 매도면 null. */
    public BigDecimal amount;
    /** 매도 수량. sellAll이면 무시. 매수면 null. */
    public Long quantity;
    /** 보유 전량 매도 여부. */
    public Boolean sellAll;
    /** 가격 방식. 지금은 OPEN(그날 시가)만. */
    public String priceType;
    /** SCHEDULED(대기), EXECUTED(체결), FAILED(실패, 사유 있음), CANCELLED(취소). */
    public String status;
    /** 실패·취소 사유. */
    public String failureReason;
    /** 체결할 운용 계획 ID(예약할 때의 진행 계획). */
    public Long planId;
    /** 체결되면 PAPER 체결({@code aim_paper_fill}) ID. */
    public Long fillId;
    public LocalDateTime createdAt;
}
