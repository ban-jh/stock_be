package org.shaloman.pj.marketdata.domain;

/** 종목 마스터의 시장·상장 상태별 종목 수. */
public record StatusCount(String exchangeCode, String listingStatus, long stocks, long commonStocks) {}
