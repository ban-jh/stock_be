package org.shaloman.pj.market.toss;

import java.util.List;

/** 일봉 한 페이지(최신순). nextBefore가 null이면 더 과거 데이터가 없습니다. */
public record TossCandlePage(List<TossDailyCandle> candles, String nextBefore) {}
