package org.shaloman.pj.market.toss;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 토스 일봉 한 개. 거래일은 KST 기준 날짜입니다. 지수 일봉은 통화가 없어 null일 수 있습니다. */
public record TossDailyCandle(LocalDate tradeDate, BigDecimal openPrice, BigDecimal highPrice, BigDecimal lowPrice,
                              BigDecimal closePrice, BigDecimal volume, String currency) {}
