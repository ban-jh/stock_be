package org.shaloman.pj.trading.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * PAPER 계좌 상태({@code aim_paper_state}, 계획마다 하나). 엔진의 {@code engine.EngineState} 중 보유를 뺀 부분입니다.
 */
public class PaperState {
    public Long planId;
    /** 현금(원, 소수 4자리). 계획을 만들 때 투자금으로 시작. */
    public BigDecimal cash;
    /** 처리한 거래일 순번(첫날 0). 아직 하루도 처리하지 않았으면 −1. 판단일·보유 기간 계산에 씀. */
    public Integer dayIndex;
    /** 마지막으로 처리한 거래일. 다음 실행은 그다음 거래일부터 이어서 처리. */
    public LocalDate lastProcessedDate;
    /** 다음 거래일 시가에 체결할 주문 목록(engine.PendingOrder 배열 JSON). */
    public String pendingJson;
}
