package org.shaloman.pj.marketdata.service;

import jakarta.annotation.PreDestroy;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.market.toss.TossListedStock;
import org.shaloman.pj.market.toss.TossStockDetail;
import org.shaloman.pj.market.toss.exception.TossApiException;
import org.shaloman.pj.market.toss.service.TossStockInfoService;
import org.shaloman.pj.marketdata.domain.CollectionStatus;
import org.shaloman.pj.marketdata.domain.CollectionTarget;
import org.shaloman.pj.marketdata.domain.StockMaster;
import org.shaloman.pj.marketdata.mapper.StockMasterMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 종목 마스터·지수 일봉·종목 일봉 수집 작업을 백그라운드 스레드 하나에서 실행합니다(동시에 하나만).
 * 토스 429·인증·IP·미설정 오류가 나면 즉시 멈추고, 다시 실행하면 저장된 지점부터 이어서 받습니다.
 */
@Service
public class MarketDataCollectionService {
    private static final Logger log = LoggerFactory.getLogger(MarketDataCollectionService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 오늘 일봉을 확정값으로 보는 시각. 정규장 15:30 이후 시간외·대체거래소(NXT) 거래가 20:00까지 있어 여유를 둡니다. */
    private static final LocalTime TODAY_FINAL_AFTER = LocalTime.of(20, 30);
    private static final List<String> MARKETS = List.of("KOSPI", "KOSDAQ");
    private static final List<String> MASTER_STATUSES = List.of("ACTIVE", "DELISTED");
    private static final int MAX_CONSECUTIVE_FAILURES = 5;
    /**
     * 토스 429 후 기다릴 시간(분). 2026-12-08 사용자 결정: 늘려 가며 기다렸다 같은 종목부터 이어 받고, 마지막 대기 뒤에도 429면 멈춤.
     * 토스는 초당 20회 외에 문서에 없는 누적 한도가 있어 약 700회 호출 뒤 429를 반환했습니다.
     */
    private final List<Integer> rateLimitWaitMinutes;
    private Sleeper sleeper = Thread::sleep;
    private final TossStockInfoService stockInfo;
    private final StockMasterMapper stockMasterMapper;
    private final DailyCandleCollector candleCollector;
    private final int historyYears;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "market-data-collector");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Job current;

    public MarketDataCollectionService(TossStockInfoService stockInfo, StockMasterMapper stockMasterMapper,
                                       DailyCandleCollector candleCollector,
                                       @Value("${stock.market-data.history-years:3}") int historyYears,
                                       @Value("${stock.market-data.rate-limit-wait-minutes:1,2,5,10,30}") List<Integer> rateLimitWaitMinutes) {
        if (historyYears < 1 || historyYears > 30) throw new IllegalArgumentException("일봉 수집 기간은 1~30년이어야 합니다.");
        this.stockInfo = stockInfo;
        this.stockMasterMapper = stockMasterMapper;
        this.candleCollector = candleCollector;
        this.historyYears = historyYears;
        if (rateLimitWaitMinutes.isEmpty() || rateLimitWaitMinutes.stream().anyMatch(m -> m < 1 || m > 120)) {
            throw new IllegalArgumentException("429 대기 시간은 1~120분 목록이어야 합니다.");
        }
        this.rateLimitWaitMinutes = List.copyOf(rateLimitWaitMinutes);
    }

    /** 테스트에서 실제로 기다리지 않도록 바꿉니다. */
    interface Sleeper { void sleep(long millis) throws InterruptedException; }

    void setSleeper(Sleeper sleeper) { this.sleeper = sleeper; }

    public synchronized CollectionStatus start(Set<CollectionTarget> targets) {
        if (targets == null || targets.isEmpty()) throw new IllegalArgumentException("수집 대상을 하나 이상 지정해야 합니다.");
        if (current != null && "RUNNING".equals(current.state)) {
            throw new ConflictException("이미 수집 작업이 실행 중입니다. 끝나거나 중지한 뒤 다시 시작하세요.");
        }
        LocalDateTime now = LocalDateTime.now(KST);
        LocalDate cutoff = now.toLocalTime().isAfter(TODAY_FINAL_AFTER) ? now.toLocalDate() : now.toLocalDate().minusDays(1);
        Job job = new Job(EnumSet.copyOf(targets), cutoff.minusYears(historyYears), cutoff, now);
        current = job;
        executor.submit(() -> run(job));
        return job.snapshot();
    }

    public CollectionStatus latest() {
        Job job = current;
        return job == null ? null : job.snapshot();
    }

    /** 실행 중인 작업에 중지를 요청합니다. 지금 받는 종목까지 저장하고 멈춥니다. */
    public CollectionStatus requestStop() {
        Job job = current;
        if (job == null || !"RUNNING".equals(job.state)) throw new ConflictException("실행 중인 수집 작업이 없습니다.");
        job.stopRequested = true;
        return job.snapshot();
    }

    @PreDestroy
    void shutdown() {
        Job job = current;
        if (job != null) job.stopRequested = true;
        executor.shutdownNow();
    }

    private void run(Job job) {
        log.info("시장 데이터 수집 시작 job={} targets={} 기간={}~{}", job.id, job.targets, job.startDate, job.cutoffDate);
        try {
            if (job.targets.contains(CollectionTarget.STOCKS)) collectStockMaster(job);
            if (job.targets.contains(CollectionTarget.INDICES)) collectIndices(job);
            if (job.targets.contains(CollectionTarget.CANDLES)) collectCandles(job);
            job.finish(job.stopRequested ? "STOPPED" : "SUCCEEDED", job.stopRequested ? "사용자 요청으로 중지했습니다. 다시 실행하면 이어서 받습니다." : null);
        } catch (StopJob stop) {
            job.finish("FAILED", stop.getMessage());
        } catch (RuntimeException exception) {
            log.error("시장 데이터 수집 실패 job={} step={}", job.id, job.currentStep, exception);
            job.finish("FAILED", "예상하지 못한 오류로 중단했습니다: " + exception.getClass().getSimpleName());
        }
        log.info("시장 데이터 수집 종료 job={} state={} 처리 {}/{} 저장 {}행 재수집 {} 없음(404) {} 실패 {} 메시지={}",
                job.id, job.state, job.processedSymbols, job.totalSymbols, job.savedCandleRows,
                job.reloadedSymbols, job.notFoundSymbols, job.failedSymbols, job.message);
    }

    private void collectStockMaster(Job job) {
        job.currentStep = "STOCKS";
        for (String market : MARKETS) {
            for (String status : MASTER_STATUSES) {
                checkStop(job);
                List<TossListedStock> listed = call(job, () -> stockInfo.listStocks(market, status));
                List<StockMaster> rows = listed.stream().map(s -> new StockMaster("KR", s.symbol(), market, s.name(),
                        s.securityType(), s.commonShare(), status, null)).toList();
                for (int i = 0; i < rows.size(); i += 500) {
                    stockMasterMapper.upsertAll(rows.subList(i, Math.min(rows.size(), i + 500)));
                }
                job.stockMasterRows += rows.size();
                log.info("종목 마스터 {} {}: {}건", market, status, rows.size());
            }
        }
        // 거래정지 여부와 발행주식수는 종목 정보 API에만 있어 일봉 수집 대상(상장 보통주)만 200개씩 확인합니다.
        List<String> targets = stockMasterMapper.findCandleTargets();
        for (int i = 0; i < targets.size(); i += 200) {
            checkStop(job);
            List<String> batch = targets.subList(i, Math.min(targets.size(), i + 200));
            List<TossStockDetail> details = call(job, () -> stockInfo.getStocks(batch));
            for (TossStockDetail detail : details) {
                stockMasterMapper.updateDetail(detail.symbol(), detail.krxTradingSuspended(), detail.sharesOutstanding());
            }
        }
    }

    private void collectIndices(Job job) {
        job.currentStep = "INDICES";
        for (String index : MARKETS) {
            checkStop(job);
            DailyCandleCollector.SyncResult result = call(job, () -> candleCollector.sync(index, true, job.startDate, job.cutoffDate));
            job.indexRows += result.savedRows();
            log.info("지수 일봉 {}: 저장 {}행, 재수집 {}", index, result.savedRows(), result.reloaded());
        }
    }

    private void collectCandles(Job job) {
        job.currentStep = "CANDLES";
        List<String> symbols = stockMasterMapper.findCandleTargets();
        if (symbols.isEmpty()) throw new StopJob("일봉 수집 대상 종목이 없습니다. 먼저 종목 마스터(STOCKS)를 수집하세요.");
        job.totalSymbols = symbols.size();
        int consecutiveFailures = 0;
        for (String symbol : symbols) {
            if (job.stopRequested) return;
            try {
                DailyCandleCollector.SyncResult result = withRateLimitWait(job, symbol,
                        () -> candleCollector.sync(symbol, false, job.startDate, job.cutoffDate));
                job.savedCandleRows += result.savedRows();
                job.invalidCandleRows += result.invalidRows();
                if (result.reloaded()) job.reloadedSymbols++;
                LocalDate earliest = result.earliestTradeDate();
                if (earliest != null) {
                    if (job.earliestTradeDate == null || earliest.isBefore(job.earliestTradeDate)) job.earliestTradeDate = earliest;
                    // 시작일보다 일주일 넘게 늦게 시작하면 상장이 늦었거나 토스가 그보다 오래된 데이터를 주지 않는 것입니다.
                    // 증분 수집은 원래 최근 며칠만 받으므로 처음 받거나 전체 재수집한 종목만 셉니다.
                    boolean fullFetch = result.reloaded() || earliest.isBefore(job.cutoffDate.minusDays(30));
                    if (fullFetch && earliest.isAfter(job.startDate.plusDays(7))) job.shortHistorySymbols++;
                }
                consecutiveFailures = 0;
            } catch (TossApiException exception) {
                if (isFatal(exception)) throw new StopJob(stopMessage(exception, symbol));
                if (exception.getHttpStatus() == 404) {
                    job.notFoundSymbols++;
                    log.warn("일봉 없음(404) symbol={}", symbol);
                } else {
                    job.failedSymbols++;
                    consecutiveFailures++;
                    log.warn("일봉 수집 실패 symbol={} code={}", symbol, exception.getErrorCode());
                }
            } catch (IllegalStateException exception) {
                job.failedSymbols++;
                consecutiveFailures++;
                log.warn("일봉 응답 처리 실패 symbol={} reason={}", symbol, exception.getMessage());
            }
            job.processedSymbols++;
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                throw new StopJob("연속 " + MAX_CONSECUTIVE_FAILURES + "개 종목에서 실패해 멈췄습니다. 마지막 종목 " + symbol + ". 서버 로그를 확인하세요.");
            }
            if (job.processedSymbols % 100 == 0) {
                log.info("일봉 수집 진행 {}/{} 저장 {}행", job.processedSymbols, job.totalSymbols, job.savedCandleRows);
            }
        }
    }

    /** 종목 마스터·지수처럼 하나라도 실패하면 작업 전체를 멈추는 호출. */
    private <T> T call(Job job, java.util.function.Supplier<T> action) {
        try {
            return withRateLimitWait(job, null, action);
        } catch (TossApiException exception) {
            throw new StopJob(stopMessage(exception, null));
        }
    }

    /**
     * 429면 정해진 시간만큼 기다렸다 같은 호출을 다시 합니다. 대기 중에도 중지 요청을 1초 안에 반영합니다.
     * 다시 성공하면 다음 429는 처음(1분)부터 기다리고, 마지막 대기 뒤에도 429면 예외를 그대로 던져 작업을 멈춥니다.
     */
    private <T> T withRateLimitWait(Job job, String symbol, java.util.function.Supplier<T> action) {
        int attempt = 0;
        LocalDateTime firstLimitedAt = null;
        while (true) {
            try {
                T result = action.get();
                if (firstLimitedAt != null) {
                    log.info("토스 429 대기 후 재개 symbol={} 처음 429 {} → 성공 {} (대기 {}회)",
                            symbol, firstLimitedAt, LocalDateTime.now(KST), attempt);
                }
                return result;
            } catch (TossApiException exception) {
                if (exception.getHttpStatus() != 429 || attempt >= rateLimitWaitMinutes.size()) throw exception;
                if (firstLimitedAt == null) firstLimitedAt = LocalDateTime.now(KST);
                int minutes = rateLimitWaitMinutes.get(attempt++);
                job.rateLimitWaits++;
                job.waitingUntil = LocalDateTime.now(KST).plusMinutes(minutes);
                log.warn("토스 429: {}분 기다린 뒤 다시 시도합니다 symbol={} 재시도 예정 {} ({}/{})",
                        minutes, symbol, job.waitingUntil, attempt, rateLimitWaitMinutes.size());
                waitMinutes(job, minutes);
                job.waitingUntil = null;
            }
        }
    }

    private void waitMinutes(Job job, int minutes) {
        long remaining = minutes * 60_000L;
        try {
            while (remaining > 0) {
                if (job.stopRequested) throw new StopJob("사용자 요청으로 중지했습니다(429 대기 중). 다시 실행하면 이어서 받습니다.");
                long step = Math.min(1000, remaining);
                sleeper.sleep(step);
                remaining -= step;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new StopJob("서버 종료로 429 대기를 중단했습니다. 다시 실행하면 이어서 받습니다.");
        }
    }

    private static boolean isFatal(TossApiException e) {
        int status = e.getHttpStatus();
        return TossApiException.NOT_CONFIGURED.equals(e.getErrorCode()) || status == 401 || status == 403 || status == 429;
    }

    private static String stopMessage(TossApiException e, String symbol) {
        String where = symbol == null ? "" : " (종목 " + symbol + ")";
        String retry = e.getRetryAfter() == null ? "" : " Retry-After=" + e.getRetryAfter();
        return "토스 API 오류로 멈췄습니다" + where + ": " + e.getErrorCode() + retry + " - " + e.getMessage() + " 다시 실행하면 이어서 받습니다.";
    }

    private static void checkStop(Job job) {
        if (job.stopRequested) throw new StopJob("사용자 요청으로 중지했습니다. 다시 실행하면 이어서 받습니다.");
    }

    private static final class StopJob extends RuntimeException {
        StopJob(String message) { super(message); }
    }

    /** 수집 스레드만 값을 바꾸고, 조회는 snapshot으로 복사해 돌려줍니다. */
    private static final class Job {
        final String id = UUID.randomUUID().toString();
        final Set<CollectionTarget> targets;
        final LocalDate startDate;
        final LocalDate cutoffDate;
        final LocalDateTime startedAt;
        volatile String state = "RUNNING";
        volatile String currentStep;
        volatile boolean stopRequested;
        volatile LocalDateTime finishedAt;
        volatile String message;
        volatile int stockMasterRows, indexRows, totalSymbols, processedSymbols, savedCandleRows, invalidCandleRows,
                reloadedSymbols, notFoundSymbols, failedSymbols, shortHistorySymbols;
        volatile LocalDate earliestTradeDate;
        volatile int rateLimitWaits;
        volatile LocalDateTime waitingUntil;

        Job(Set<CollectionTarget> targets, LocalDate startDate, LocalDate cutoffDate, LocalDateTime startedAt) {
            this.targets = targets;
            this.startDate = startDate;
            this.cutoffDate = cutoffDate;
            this.startedAt = startedAt;
        }

        void finish(String finalState, String finalMessage) {
            message = finalMessage;
            finishedAt = LocalDateTime.now(KST);
            currentStep = null;
            state = finalState;
        }

        CollectionStatus snapshot() {
            return new CollectionStatus(id, state, new ArrayList<>(targets), currentStep, startDate, cutoffDate,
                    startedAt, finishedAt, stockMasterRows, indexRows, totalSymbols, processedSymbols,
                    savedCandleRows, invalidCandleRows, reloadedSymbols, notFoundSymbols, failedSymbols,
                    shortHistorySymbols, earliestTradeDate, rateLimitWaits, waitingUntil, message);
        }
    }
}
