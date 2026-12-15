package org.shaloman.pj.trading.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * PAPER 가상 계좌의 보유 종목({@code aim_paper_position} 한 행). 엔진의 {@code engine.Position}을 DB에 저장한 모양입니다.
 * 하루 처리 뒤 계획의 보유를 모두 지우고 다시 넣습니다(같은 트랜잭션).
 */
public class PaperPosition {
    public Long planId;
    /** 종목코드. */
    public String symbol;
    /** KOSPI/KOSDAQ(매도 세율 선택용). */
    public String exchangeCode;
    /** 보유 주식 수. */
    public Long quantity;
    /** 슬리피지 반영 평균 매수가(원, 소수 8자리). 손절 기준. */
    public BigDecimal entryPrice;
    /** 매수에 쓴 돈(체결 금액 + 수수료, 원, 소수 4자리). 실현손익 기준. */
    public BigDecimal entryCost;
    /** 첫 매수 체결일. */
    public LocalDate entryDate;
    /** 첫 매수 체결일의 거래일 순번(보유 기간 계산용). */
    public Integer entryDayIndex;
    /** 매수 후 최고가(원, 소수 8자리). 최고가 대비 하락 매도(S4) 기준. 04 스크립트 적용 전에 저장된 행은 null. */
    public BigDecimal peakPrice;
    /** 보유 기간이 찼지만 상승 중이라 계속 보유하는 상태인지(S4). */
    public boolean trailingActive;
    /** 누가 만든 보유인지. 지금은 SYSTEM(가상매매)만. 토스 앱 직접 매매 구분(10단계)을 위한 자리. */
    public String source;
}
