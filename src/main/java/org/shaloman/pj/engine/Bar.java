package org.shaloman.pj.engine;

import java.time.LocalDate;

/**
 * 엔진이 쓰는 일봉 한 개입니다. 가격은 수정주가(액면분할·배당 등을 반영해 과거 가격을 고친 값)이며,
 * 금액 계산은 원 단위 {@code double}로 합니다. DB의 {@code aim_daily_candle} 한 행에 해당합니다.
 *
 * @param date   거래일(KST)
 * @param open   시가(원). 다음 날 주문은 이 가격으로 체결합니다
 * @param high   고가(원)
 * @param low    저가(원). 손절 발동 여부를 이 값으로 판단합니다
 * @param close  종가(원). 판단·평가에 씁니다
 * @param volume 거래량(주). 0이면 그날 거래가 없던 것으로 봅니다
 */
public record Bar(LocalDate date, double open, double high, double low, double close, double volume) {}
