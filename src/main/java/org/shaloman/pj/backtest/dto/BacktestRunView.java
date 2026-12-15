package org.shaloman.pj.backtest.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 백테스트 실행 요약(화면 계약 BacktestRun). 비율은 소수입니다(0.12 = 12%).
 *
 * @param runId            실행 ID(UUID 문자열)
 * @param segment          FULL(전체), TRAIN(앞 70%), TEST(뒤 30%)
 * @param costMode         ZERO, BASE, DOUBLE
 * @param status           RUNNING, SUCCEEDED, FAILED (DB의 COMPLETED를 화면 용어 SUCCEEDED로 바꿈)
 * @param metrics          성과 지표({@code engine.Metrics}). 실행 중·실패면 null
 * @param benchmarkReturn  같은 기간 KOSPI 수익률
 * @param survivorshipNote 생존 편향 안내 문장
 * @param message          실패 사유
 * @param initialCash      가상 시작 금액(원)
 */
public record BacktestRunView(String runId, String strategyCode, int strategyVersion, LocalDate startDate, LocalDate endDate,
                              String segment, String costMode, String status, Map<String, Object> metrics,
                              Double benchmarkReturn, String survivorshipNote, String message,
                              LocalDateTime createdAt, LocalDateTime finishedAt, Long initialCash) {}
