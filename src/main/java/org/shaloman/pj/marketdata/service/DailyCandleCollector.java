package org.shaloman.pj.marketdata.service;

import org.shaloman.pj.market.toss.TossCandlePage;
import org.shaloman.pj.market.toss.TossDailyCandle;
import org.shaloman.pj.market.toss.service.TossChartService;
import org.shaloman.pj.marketdata.domain.DailyCandle;
import org.shaloman.pj.marketdata.mapper.DailyCandleMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 한 종목(또는 지수)의 일봉을 DB와 맞춥니다.
 * 처음이면 시작일부터 전체를 받고, 이미 있으면 마지막 저장일 이후만 받습니다.
 * 이때 겹치는 날짜의 종가가 저장값과 다르면 수정주가가 다시 계산된 것이므로 그 종목 전체를 다시 받습니다.
 */
@Component
public class DailyCandleCollector {
    static final String MARKET = "KR";
    private static final int INSERT_CHUNK = 500;
    /** 증분 조회 때 저장된 날짜와 겹치게 더 받는 일수(달력 기준). */
    private static final int OVERLAP_DAYS = 10;
    private final TossChartService chart;
    private final DailyCandleMapper mapper;

    public DailyCandleCollector(TossChartService chart, DailyCandleMapper mapper) {
        this.chart = chart;
        this.mapper = mapper;
    }

    /** 결과: 저장한 행 수, 가격이 0 이하 등 잘못되어 건너뛴 행 수, 전체 재수집 여부, 받은 가장 이른 거래일(없으면 null). */
    public record SyncResult(int savedRows, int invalidRows, boolean reloaded, LocalDate earliestTradeDate) {}

    public SyncResult sync(String symbol, boolean index, LocalDate startDate, LocalDate cutoffDate) {
        LocalDate last = mapper.findLastTradeDate(MARKET, symbol);
        if (last == null) {
            return full(symbol, index, startDate, cutoffDate, false);
        }
        if (!last.isBefore(cutoffDate)) {
            return new SyncResult(0, 0, false, null);
        }
        LocalDate fetchFrom = last.minusDays(OVERLAP_DAYS);
        int firstCount = (int) Math.min(TossChartService.MAX_COUNT, Math.max(20, ChronoUnit.DAYS.between(fetchFrom, cutoffDate) + 1));
        List<TossDailyCandle> fetched = fetchUntil(symbol, index, fetchFrom, cutoffDate, firstCount);
        // 저장하지 않는 잘못된 일봉은 비교에서 뺍니다(매번 재수집되는 것을 막음).
        List<TossDailyCandle> overlap = fetched.stream().filter(c -> !c.tradeDate().isAfter(last) && valid(c)).toList();
        if (overlap.isEmpty() || adjustedPricesChanged(symbol, overlap)) {
            mapper.deleteSymbol(MARKET, symbol);
            return full(symbol, index, startDate, cutoffDate, true);
        }
        List<TossDailyCandle> newer = fetched.stream().filter(c -> c.tradeDate().isAfter(last)).toList();
        int saved = save(symbol, index, newer);
        return new SyncResult(saved, newer.size() - saved, false, earliest(newer));
    }

    private SyncResult full(String symbol, boolean index, LocalDate startDate, LocalDate cutoffDate, boolean reloaded) {
        List<TossDailyCandle> fetched = fetchUntil(symbol, index, startDate, cutoffDate, TossChartService.MAX_COUNT);
        int saved = save(symbol, index, fetched);
        return new SyncResult(saved, fetched.size() - saved, reloaded, earliest(fetched));
    }

    /** 최신 페이지부터 과거로 내려가며 [from, cutoff] 구간 일봉을 모읍니다. */
    private List<TossDailyCandle> fetchUntil(String symbol, boolean index, LocalDate from, LocalDate cutoff, int firstCount) {
        List<TossDailyCandle> rows = new ArrayList<>();
        String before = null;
        int count = firstCount;
        while (true) {
            TossCandlePage page = index ? chart.getIndexDailyCandles(symbol, count, before)
                    : chart.getDailyCandles(symbol, count, before);
            if (page.candles().isEmpty()) break;
            LocalDate oldest = null;
            for (TossDailyCandle candle : page.candles()) {
                LocalDate date = candle.tradeDate();
                if (oldest == null || date.isBefore(oldest)) oldest = date;
                if (!date.isBefore(from) && !date.isAfter(cutoff)) rows.add(candle);
            }
            if (page.nextBefore() == null || oldest.isBefore(from) || page.nextBefore().equals(before)) break;
            before = page.nextBefore();
            count = TossChartService.MAX_COUNT;
        }
        // 페이지 경계에서 같은 날짜가 두 번 올 수 있어 날짜별 하나만 남깁니다.
        Map<LocalDate, TossDailyCandle> byDate = new HashMap<>();
        rows.forEach(c -> byDate.putIfAbsent(c.tradeDate(), c));
        return byDate.values().stream().sorted(Comparator.comparing(TossDailyCandle::tradeDate)).toList();
    }

    private boolean adjustedPricesChanged(String symbol, List<TossDailyCandle> overlap) {
        LocalDate from = overlap.get(0).tradeDate();
        LocalDate to = overlap.get(overlap.size() - 1).tradeDate();
        Map<LocalDate, DailyCandle> stored = new HashMap<>();
        mapper.findRange(MARKET, symbol, from, to).forEach(c -> stored.put(c.tradeDate(), c));
        for (TossDailyCandle candle : overlap) {
            DailyCandle saved = stored.get(candle.tradeDate());
            if (saved == null || saved.closePrice().compareTo(candle.closePrice()) != 0) return true;
        }
        return false;
    }

    /** DB CHECK(가격 > 0, 고가 ≥ 저가, 거래량 ≥ 0)를 통과하는 일봉만 저장하고 저장한 수를 돌려줍니다. */
    private int save(String symbol, boolean index, List<TossDailyCandle> candles) {
        List<DailyCandle> rows = candles.stream().filter(DailyCandleCollector::valid).map(c -> new DailyCandle(MARKET, symbol, c.tradeDate(),
                c.openPrice(), c.highPrice(), c.lowPrice(), c.closePrice(), c.volume(),
                c.currency() == null ? "KRW" : c.currency(), !index, index)).toList();
        for (int i = 0; i < rows.size(); i += INSERT_CHUNK) {
            mapper.upsertAll(rows.subList(i, Math.min(rows.size(), i + INSERT_CHUNK)));
        }
        return rows.size();
    }

    static boolean valid(TossDailyCandle c) {
        return c.openPrice().signum() > 0 && c.highPrice().signum() > 0 && c.lowPrice().signum() > 0
                && c.closePrice().signum() > 0 && c.highPrice().compareTo(c.lowPrice()) >= 0 && c.volume().signum() >= 0;
    }

    private static LocalDate earliest(List<TossDailyCandle> candles) {
        return candles.isEmpty() ? null : candles.get(0).tradeDate();
    }
}
