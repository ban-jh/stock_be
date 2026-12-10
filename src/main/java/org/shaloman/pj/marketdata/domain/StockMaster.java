package org.shaloman.pj.marketdata.domain;

/** aim_stock_master 한 줄. 토스 전체 종목 목록을 수집한 날 기준의 스냅샷입니다. */
public record StockMaster(String marketCode, String symbol, String exchangeCode, String displayName,
                          String securityType, Boolean commonShare, String listingStatus, Boolean tradingSuspended) {}
