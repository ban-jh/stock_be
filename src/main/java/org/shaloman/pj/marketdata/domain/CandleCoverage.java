package org.shaloman.pj.marketdata.domain;

import java.time.LocalDate;

/** 일봉 보유 현황 요약: 종목 수, 행 수, 가장 이른·늦은 거래일. */
public record CandleCoverage(boolean isIndex, long symbols, long candleRows, LocalDate firstTradeDate, LocalDate lastTradeDate) {}
