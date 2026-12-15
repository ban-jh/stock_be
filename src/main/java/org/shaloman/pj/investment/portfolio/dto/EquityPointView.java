package org.shaloman.pj.investment.portfolio.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 자산 곡선 한 점(화면 계약 EquityPoint). benchmark는 같은 날 KOSPI 종가입니다. */
public record EquityPointView(LocalDate tradeDate, BigDecimal equity, BigDecimal benchmark) {}
