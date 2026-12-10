package org.shaloman.pj.market.toss;

/** 토스 전체 종목 목록(`/api/v1/stocks/all`)의 한 줄. 시장과 상장 상태는 요청 조건으로 정해지므로 함께 담습니다. */
public record TossListedStock(String symbol, String name, String market, String listingStatus,
                              String securityType, Boolean commonShare) {}
