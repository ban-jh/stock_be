package org.shaloman.pj.marketdata.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** aim_daily_candle 한 줄. 종목 일봉은 수정주가, 지수 일봉은 isIndex=true입니다. */
public record DailyCandle(String marketCode, String symbol, LocalDate tradeDate, BigDecimal openPrice,
                          BigDecimal highPrice, BigDecimal lowPrice, BigDecimal closePrice, BigDecimal volume,
                          String currencyCode, boolean adjusted, boolean isIndex) {}
