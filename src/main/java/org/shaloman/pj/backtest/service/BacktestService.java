package org.shaloman.pj.backtest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.shaloman.pj.backtest.dto.BacktestDetailView;
import org.shaloman.pj.backtest.dto.BacktestRunView;
import org.shaloman.pj.backtest.dto.CreateBacktestRequest;
import org.shaloman.pj.backtest.mapper.BacktestMapper;
import org.shaloman.pj.backtest.mapper.BacktestRunRow;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.engine.BacktestResult;
import org.shaloman.pj.engine.BacktestRunner;
import org.shaloman.pj.engine.EquityPoint;
import org.shaloman.pj.engine.MarketDataView;
import org.shaloman.pj.engine.StrategyConfig;
import org.shaloman.pj.engine.StrategyConfigValidator;
import org.shaloman.pj.engine.Trade;
import org.shaloman.pj.investment.portfolio.dto.TradeView;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.marketdata.service.EngineDataLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 백테스트 실행(비동기, 한 번에 하나)과 결과 조회. 요청하면 RUNNING으로 저장하고 바로 돌려준 뒤 뒤에서 계산합니다.
 * 같은 데이터로 비용 0·기본·2배를 함께 돌려 민감도를 저장하고, 요청한 비용 설정의 거래·자산만 상세로 저장합니다.
 * <p>
 * 한 번에 하나만 돌리는 이유: 3년 × 약 2,600종목 일봉을 메모리에 모두 올리므로 동시에 여러 개를 돌리면 메모리가 모자랍니다.
 * 계산 결과는 가상 시뮬레이션이며 실제 계좌·주문과 관계없습니다.
 */
@Service
public class BacktestService {
    private static final Logger log = LoggerFactory.getLogger(BacktestService.class);
    /** 파라미터를 정하는 앞 구간 비율. 나머지 30%는 정한 값을 한 번만 검증하는 데 씁니다(과최적화 방지). */
    static final double TRAIN_RATIO = 0.7;
    /** 시작 금액을 비웠을 때 쓰는 가상 금액(원). 지표는 비율이라 금액 크기와 거의 무관하지만 정수 주식 수 때문에 약간 달라질 수 있음 */
    static final long DEFAULT_INITIAL_CASH = 10_000_000L;
    /** 생존 편향 안내. 결과 화면에 항상 함께 보여 줍니다. */
    static final String SURVIVORSHIP_NOTE = "현재 상장 종목만 사용(상장폐지 종목은 토스가 제공하지 않아 측정 불가). 결과가 실제보다 좋게 나올 수 있습니다.";

    private final BacktestMapper mapper;
    private final StrategyMapper strategies;
    private final EngineDataLoader data;
    private final JsonMapper json;
    /** 백테스트 전용 작업 스레드 하나. 데몬 스레드라 서버 종료를 막지 않습니다. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "backtest-worker");
        t.setDaemon(true);
        return t;
    });

    public BacktestService(BacktestMapper mapper, StrategyMapper strategies, EngineDataLoader data, JsonMapper json) {
        this.mapper = mapper;
        this.strategies = strategies;
        this.data = data;
        this.json = json;
    }

    /**
     * 백테스트를 시작합니다. 검사(전략 버전·설정·기간·실행 중 여부)를 통과하면 RUNNING으로 저장하고 바로 돌려줍니다.
     * synchronized: 두 요청이 동시에 "실행 중 없음"을 확인하고 둘 다 시작하는 것을 막습니다.
     *
     * @throws ResourceNotFoundException 전략 버전이 없을 때(404)
     * @throws IllegalArgumentException  설정이 틀리거나 기간이 잘못됐을 때(400)
     * @throws ConflictException         이미 실행 중일 때(409)
     */
    public synchronized BacktestRunView start(CreateBacktestRequest req) {
        StrategyVersion version = strategies.findByCodeAndVersion(req.strategyCode(), req.strategyVersion());
        if (version == null) throw new ResourceNotFoundException("전략 버전을 찾을 수 없습니다.");
        StrategyConfig config = StrategyConfigValidator.parse(json.readTree(version.getConfigJson()));
        if (req.endDate().isBefore(req.startDate())) throw new IllegalArgumentException("종료일이 시작일보다 앞섭니다.");
        if (mapper.countRunning() > 0) throw new ConflictException("이미 실행 중인 백테스트가 있습니다. 끝난 뒤 다시 실행하세요.");

        // 거래일 달력 = 기간 안의 KOSPI 지수 일봉 날짜. 그중 요청한 구간(전체/앞 70%/뒤 30%)만 사용
        List<LocalDate> calendar = segment(new ArrayList<>(data.indexCloses(EngineDataLoader.BENCHMARK, req.startDate(), req.endDate()).keySet()), req.segment());
        if (calendar.size() < 2) throw new IllegalArgumentException("선택한 기간에 KOSPI 지수 일봉이 2거래일 이상 없습니다. 시장 데이터 수집 범위를 확인하세요.");
        long cash = req.initialCash() == null ? DEFAULT_INITIAL_CASH : req.initialCash();
        String runId = UUID.randomUUID().toString();
        BacktestRunRow row = new BacktestRunRow(runId, version.getStrategyCode(), version.getVersionNo(), version.getConfigJson(),
                calendar.get(0), calendar.get(calendar.size() - 1), role(req.segment()), req.costMode(), BigDecimal.valueOf(cash),
                "RUNNING", null, null, null, null, null);
        mapper.insertRun(row);
        worker.submit(() -> execute(runId, config, calendar, req.costMode(), cash));
        return view(mapper.findById(runId));
    }

    /** 서버 재시작으로 끊긴 실행을 실패로 정리합니다. */
    public int failInterrupted() { return mapper.failAllRunning("서버 재시작으로 중단됨"); }

    /** 최근 실행 100건 요약. */
    public List<BacktestRunView> list() { return mapper.findAll(100).stream().map(this::view).toList(); }

    /** 실행 상세. 민감도는 데이터 메모 JSON 안에 저장해 두었다가 꺼냅니다. */
    public BacktestDetailView detail(String runId) {
        BacktestRunRow row = mapper.findById(runId);
        if (row == null) throw new ResourceNotFoundException("백테스트 실행을 찾을 수 없습니다.");
        List<TradeView> trades = mapper.findTrades(runId).stream().map(BacktestService::trade).toList();
        Map<String, Object> notes = readMap(row.dataNotesJson());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sensitivity = notes == null ? List.of() : (List<Map<String, Object>>) notes.getOrDefault("sensitivity", List.of());
        return new BacktestDetailView(view(row), mapper.findEquity(runId), trades, sensitivity, row.configJson(), notes);
    }

    /**
     * 작업 스레드에서 실제 계산을 합니다. 어떤 오류든 잡아 FAILED와 사유로 남기고, 스레드는 계속 살아 있게 합니다.
     */
    private void execute(String runId, StrategyConfig config, List<LocalDate> calendar, String costMode, long cash) {
        long started = System.currentTimeMillis();
        try {
            // 첫 판단일에 지표를 계산할 수 있도록 시작일보다 warmupDays 거래일 앞부터 읽음
            LocalDate dataFrom = data.tradingDaysBefore(calendar.get(0), config.warmupDays());
            LocalDate end = calendar.get(calendar.size() - 1);
            // false: 지금 거래정지 여부로 거르지 않음(과거 시점에는 알 수 없던 정보라서)
            Map<String, String> candidates = data.commonStocks(false);
            var series = data.series(candidates, dataFrom, end);
            Map<LocalDate, Double> benchmark = data.indexCloses(EngineDataLoader.BENCHMARK, calendar.get(0), end);
            var market = data.marketSeries(dataFrom, end);  // 시장 추세 조건용(준비 구간 포함)
            List<String> symbols = series.stream().map(s -> s.symbol()).toList();

            // 같은 데이터로 비용만 바꿔 세 번 돌림. 시세 창(MarketDataView)은 기준일이 앞으로만 가므로 매번 새로 만듦
            Map<String, BacktestResult> results = new LinkedHashMap<>();
            for (String mode : List.of("ZERO", "BASE", "DOUBLE")) {
                StrategyConfig c = config.withCosts(switch (mode) {
                    case "ZERO" -> StrategyConfig.Costs.ZERO;
                    case "DOUBLE" -> config.costs().scaled(2);
                    default -> config.costs();
                });
                results.put(mode, BacktestRunner.run(c, new MarketDataView(series, market), calendar, symbols, benchmark, cash));
            }
            // 요청한 비용 설정의 결과만 체결·자산 상세로 저장
            BacktestResult main = results.get(costMode);
            saveDetail(runId, main);

            List<Map<String, Object>> sensitivity = new ArrayList<>();
            results.forEach((mode, r) -> {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("costMode", mode);
                s.put("totalReturn", r.metrics().get("totalReturn"));
                s.put("maxDrawdown", r.metrics().get("maxDrawdown"));
                s.put("tradeCount", r.metrics().get("tradeCount"));
                sensitivity.add(s);
            });
            Map<String, Object> metrics = new LinkedHashMap<>(main.metrics());
            metrics.put("decisionDays", main.decisionDays());
            Map<String, Object> notes = new LinkedHashMap<>();
            notes.put("survivorshipNote", SURVIVORSHIP_NOTE);
            notes.put("delistedSymbols", null);  // 토스가 상장폐지 종목을 주지 않아 측정 불가 → null
            notes.put("candidateSymbols", candidates.size());
            notes.put("symbolsWithData", series.size());
            notes.put("dataFrom", dataFrom.toString());
            notes.put("benchmark", EngineDataLoader.BENCHMARK);
            notes.put("costsUsed", Map.of("ZERO", StrategyConfig.Costs.ZERO, "BASE", config.costs(), "DOUBLE", config.costs().scaled(2)));
            notes.put("sensitivity", sensitivity);
            notes.put("limitDownStopCount", main.metrics().get("limitDownStopCount"));
            notes.put("elapsedMillis", System.currentTimeMillis() - started);
            mapper.finish(runId, json.writeValueAsString(metrics), json.writeValueAsString(notes));
            log.info("백테스트 완료 runId={} 거래일={} 거래={} 소요={}ms", runId, calendar.size(), main.trades().size(), System.currentTimeMillis() - started);
        } catch (Exception e) {
            log.warn("백테스트 실패 runId={}", runId, e);
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            mapper.fail(runId, m.length() > 900 ? m.substring(0, 900) : m);
        } catch (OutOfMemoryError e) {  // 큰 데이터라 발생 가능. 스레드를 죽이지 않고 실패로 기록
            mapper.fail(runId, "메모리가 부족합니다. 기간을 줄여 다시 실행하세요.");
        }
    }

    /**
     * 체결과 일별 자산을 저장합니다. 한 번에 너무 큰 INSERT를 만들지 않도록 500행씩 나눕니다.
     * 금액은 DB DECIMAL 자릿수에 맞춰 반올림합니다(가격 8자리, 금액 4자리).
     */
    private void saveDetail(String runId, BacktestResult r) {
        List<Map<String, Object>> trades = new ArrayList<>();
        for (Trade t : r.trades()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("symbol", t.symbol());
            m.put("side", t.side());
            m.put("tradeDate", t.tradeDate());
            m.put("quantity", t.quantity());
            m.put("price", money(t.price(), 8));
            m.put("commission", money(t.commission(), 4));
            m.put("tax", money(t.tax(), 4));
            m.put("realizedPnl", t.realizedPnl() == null ? null : money(t.realizedPnl(), 4));
            m.put("reason", t.reason());
            m.put("limitDownFlag", t.limitDownFlag());
            trades.add(m);
        }
        for (int i = 0; i < trades.size(); i += 500) mapper.insertTrades(runId, trades.subList(i, Math.min(trades.size(), i + 500)));
        List<Map<String, Object>> equity = new ArrayList<>();
        for (EquityPoint p : r.equity()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tradeDate", p.date());
            m.put("cash", money(p.cash(), 4));
            m.put("holdingsValue", money(p.holdingsValue(), 4));
            m.put("totalEquity", money(p.totalEquity(), 4));
            m.put("benchmark", p.benchmark() == null ? null : money(p.benchmark(), 8));
            equity.add(m);
        }
        for (int i = 0; i < equity.size(); i += 500) mapper.insertEquity(runId, equity.subList(i, Math.min(equity.size(), i + 500)));
    }

    /** 거래일 목록을 앞 70%(TRAIN) / 뒤 30%(TEST) / 전체(FULL)로 자릅니다. 경계 날짜는 TEST에 들어갑니다. */
    static List<LocalDate> segment(List<LocalDate> days, String segment) {
        int cut = (int) Math.floor(days.size() * TRAIN_RATIO);
        return switch (segment) {
            case "TRAIN" -> days.subList(0, cut);
            case "TEST" -> days.subList(cut, days.size());
            default -> days;
        };
    }

    /** 화면 용어(segment) → DB 컬럼 값(period_role). */
    private static String role(String segment) {
        return switch (segment) {
            case "TRAIN" -> "IN_SAMPLE";
            case "TEST" -> "OUT_OF_SAMPLE";
            default -> "FULL";
        };
    }

    /** DB 컬럼 값(period_role) → 화면 용어(segment). */
    private static String segmentOf(String role) {
        return switch (role) {
            case "IN_SAMPLE" -> "TRAIN";
            case "OUT_OF_SAMPLE" -> "TEST";
            default -> "FULL";
        };
    }

    /** DB 행을 화면 응답으로 바꿉니다. 상태 COMPLETED는 화면 용어 SUCCEEDED로 바꿉니다. */
    private BacktestRunView view(BacktestRunRow r) {
        Map<String, Object> metrics = readMap(r.metricsJson());
        Map<String, Object> notes = readMap(r.dataNotesJson());
        Double bench = metrics == null || metrics.get("benchmarkReturn") == null ? null : ((Number) metrics.get("benchmarkReturn")).doubleValue();
        String status = "COMPLETED".equals(r.status()) ? "SUCCEEDED" : r.status();
        return new BacktestRunView(r.runId(), r.strategyCode(), r.strategyVersion(), r.startDate(), r.endDate(),
                segmentOf(r.periodRole()), r.costMode(), status, metrics, bench,
                notes == null ? SURVIVORSHIP_NOTE : (String) notes.get("survivorshipNote"), r.errorMessage(),
                r.startedAt(), r.finishedAt(), r.initialCash() == null ? null : r.initialCash().longValue());
    }

    /** DB 체결 행 → 화면 거래 행. 금액 = 가격 × 수량(원 단위 반올림), 비용 = 수수료 + 세금. */
    private static TradeView trade(Map<String, Object> m) {
        BigDecimal qty = new BigDecimal(m.get("quantity").toString());
        BigDecimal price = (BigDecimal) m.get("price");
        BigDecimal cost = ((BigDecimal) m.get("commission")).add((BigDecimal) m.get("tax"));
        Object limit = m.get("limitDownFlag");
        boolean limitDown = limit instanceof Boolean b ? b : limit instanceof Number n && n.intValue() != 0;
        return new TradeView(toDate(m.get("tradeDate")), (String) m.get("symbol"), (String) m.get("displayName"), (String) m.get("side"),
                qty.longValue(), price, price.multiply(qty).setScale(0, RoundingMode.HALF_UP), cost,
                (BigDecimal) m.get("realizedPnl"), TradeView.reasonCode((String) m.get("reason")), null, limitDown, "SYSTEM");
    }

    /** JDBC 드라이버마다 날짜 타입이 달라 LocalDate로 맞춥니다. */
    private static LocalDate toDate(Object o) {
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(o.toString().substring(0, 10));
    }

    private Map<String, Object> readMap(String text) {
        if (text == null || text.isBlank()) return null;
        return json.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    /** double → BigDecimal(소수 scale자리 반올림). DB 저장용. */
    private static BigDecimal money(double v, int scale) { return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP); }
}
