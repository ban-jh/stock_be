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
 */
public record Position(String symbol, String exchange, long quantity, double entryPrice, double entryCost,
                       LocalDate entryDate, int entryDayIndex) {}
