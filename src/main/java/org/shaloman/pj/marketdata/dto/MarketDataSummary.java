package org.shaloman.pj.marketdata.dto;

import org.shaloman.pj.marketdata.domain.CandleCoverage;
import org.shaloman.pj.marketdata.domain.StatusCount;

import java.util.List;

/** 저장된 시장 데이터 현황: 시장·상태별 종목 수, 일봉 보유 범위(종목/지수). */
public record MarketDataSummary(List<StatusCount> stockMaster, List<CandleCoverage> candles) {}
