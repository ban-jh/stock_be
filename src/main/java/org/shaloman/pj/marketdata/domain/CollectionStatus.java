package org.shaloman.pj.marketdata.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 수집 작업 상태(서버 메모리에만 보관, 재시작하면 사라짐).
 * state: RUNNING / SUCCEEDED / FAILED / STOPPED. 시각은 KST입니다.
 * rateLimitWaits: 토스 429로 기다린 횟수, waitingUntil: 지금 기다리는 중이면 재시도 예정 시각.
 */
public record CollectionStatus(String jobId, String state, List<CollectionTarget> targets, String currentStep,
                               LocalDate startDate, LocalDate cutoffDate,
                               LocalDateTime startedAt, LocalDateTime finishedAt,
                               int stockMasterRows, int indexRows,
                               int totalSymbols, int processedSymbols, int savedCandleRows, int invalidCandleRows,
                               int reloadedSymbols, int notFoundSymbols, int failedSymbols, int shortHistorySymbols,
                               LocalDate earliestTradeDate, int rateLimitWaits, LocalDateTime waitingUntil,
                               String message) {}
