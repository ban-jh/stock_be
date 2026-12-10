package org.shaloman.pj.marketdata.domain;

/** 수집 대상. 실행 순서는 STOCKS → INDICES → CANDLES입니다(종목 일봉은 종목 마스터가 있어야 대상이 정해짐). */
public enum CollectionTarget { STOCKS, INDICES, CANDLES }
