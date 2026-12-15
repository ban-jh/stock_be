package org.shaloman.pj.backtest.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * aim_backtest_run 한 행(DB 모양 그대로). 화면용으로는 {@code BacktestService}가 {@code BacktestRunView}로 바꿉니다.
 *
 * @param periodRole    DB 컬럼 이름. 화면의 segment(FULL/TRAIN/TEST)
 * @param configJson    실행 당시 전략 설정 사본
 * @param status        RUNNING, COMPLETED, FAILED
 * @param metricsJson   지표 JSON(성공 시)
 * @param dataNotesJson 데이터 한계 메모 JSON(성공 시)
 * @param errorMessage  실패 사유
 */
public record BacktestRunRow(String runId, String strategyCode, Integer strategyVersion, String configJson,
                             LocalDate startDate, LocalDate endDate, String periodRole, String costMode,
                             BigDecimal initialCash, String status, String metricsJson, String dataNotesJson,
                             LocalDateTime startedAt, LocalDateTime finishedAt, String errorMessage) {}
