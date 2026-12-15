package org.shaloman.pj.engine;

import java.time.LocalDate;

/**
 * 보유 종목 한 개입니다. 값이 바뀌면(추가 매수, 일부 매도) 새 객체로 바꿔 넣습니다(record라 변경 불가).
 *
 * @param symbol        종목코드(6자리)
 * @param exchange      KOSPI 또는 KOSDAQ. 매도 세율을 고를 때 씁니다
 * @param quantity      보유 주식 수(정수, 0보다 큼)
 * @param entryPrice    슬리피지를 반영한 평균 매수가(원). 손절가 = entryPrice × (1 − 손절%/100)
 * @param entryCost     매수에 실제로 쓴 돈(체결 금액 + 매수 수수료, 원). 실현손익 계산의 기준
 * @param entryDate     첫 매수 체결일
 * @param entryDayIndex 첫 매수 체결일의 거래일 순번({@link EngineState#dayIndex}). 보유 기간(거래일 수) 계산에 씁니다
 * @param peakPrice     매수한 날부터 마지막으로 처리한 날까지의 최고가(원). 매수 직후에는 매수가. S4 매도 기준
 * @param trailing      보유 기간이 찼지만 상승 중이라 계속 보유하는 상태인지. true이면 최고가 대비 하락(S4)으로 판다
 */
public record Position(String symbol, String exchange, long quantity, double entryPrice, double entryCost,
                       LocalDate entryDate, int entryDayIndex, double peakPrice, boolean trailing) {

    /** 오늘 고가까지 반영한 사본. 최고가는 올라가기만 합니다. */
    public Position withHigh(double high) {
        return high <= peakPrice ? this
                : new Position(symbol, exchange, quantity, entryPrice, entryCost, entryDate, entryDayIndex, high, trailing);
    }

    /** 계속 보유(S4 감시) 상태로 바꾼 사본. 한 번 켜지면 팔 때까지 유지합니다. */
    public Position startTrailing() {
        return new Position(symbol, exchange, quantity, entryPrice, entryCost, entryDate, entryDayIndex, peakPrice, true);
    }
}
