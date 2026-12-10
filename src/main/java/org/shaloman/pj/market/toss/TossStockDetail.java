package org.shaloman.pj.market.toss;

/** 토스 종목 정보(`/api/v1/stocks`) 중 수집에 쓰는 필드. 거래정지는 KRX 기준입니다. */
public record TossStockDetail(String symbol, String name, String market, String securityType,
                              Boolean commonShare, String status, Boolean krxTradingSuspended) {}
