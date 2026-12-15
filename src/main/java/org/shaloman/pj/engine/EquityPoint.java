package org.shaloman.pj.engine;

import java.time.LocalDate;

/**
 * 하루 장 마감 기준 자산 한 점입니다. 자산 곡선 차트와 최대 낙폭·변동성 계산에 씁니다.
 *
 * @param date          거래일
 * @param cash          현금(원)
 * @param holdingsValue 보유 종목을 그날 종가로 평가한 금액(원)
 * @param totalEquity   총자산 = 현금 + 보유 평가액(원)
 * @param benchmark     같은 날 비교 지수(KOSPI) 종가. 지수 일봉이 없으면 null
 */
public record EquityPoint(LocalDate date, double cash, double holdingsValue, double totalEquity, Double benchmark) {}
