package org.shaloman.pj.marketdata.service;

import org.junit.jupiter.api.Test;
import org.shaloman.pj.market.toss.TossCandlePage;
import org.shaloman.pj.market.toss.TossDailyCandle;
import org.shaloman.pj.market.toss.service.TossChartService;
import org.shaloman.pj.marketdata.domain.DailyCandle;
import org.shaloman.pj.marketdata.mapper.DailyCandleMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DailyCandleCollectorTest {
    private static final LocalDate START = LocalDate.of(2023, 12, 1);
    private static final LocalDate CUTOFF = LocalDate.of(2026, 12, 7);
    private final TossChartService chart = mock(TossChartService.class);
    private final DailyCandleMapper mapper = mock(DailyCandleMapper.class);
    private final DailyCandleCollector collector = new DailyCandleCollector(chart, mapper);

    private static TossDailyCandle candle(LocalDate date, String close) {
        BigDecimal c = new BigDecimal(close);
        return new TossDailyCandle(date, c, c, c, c, BigDecimal.TEN, "KRW");
    }

    private static DailyCandle stored(LocalDate date, String close) {
        BigDecimal c = new BigDecimal(close);
        return new DailyCandle("KR", "005930", date, c, c, c, c, BigDecimal.TEN, "KRW", true, false);
    }

    @SuppressWarnings("unchecked")
    private List<DailyCandle> savedRows() {
        List<DailyCandle> all = new ArrayList<>();
        var captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(mapper, atLeastOnce()).upsertAll(captor.capture());
        captor.getAllValues().forEach(list -> all.addAll((List<DailyCandle>) list));
        return all;
    }

    @Test
    void firstSyncPagesBackUntilStartDateAndKeepsOnlyRange() {
        when(mapper.findLastTradeDate("KR", "005930")).thenReturn(null);
        when(chart.getDailyCandles("005930", 200, null)).thenReturn(new TossCandlePage(List.of(
                candle(CUTOFF.plusDays(1), "9"), candle(CUTOFF, "8"), candle(LocalDate.of(2025, 1, 2), "7")), "p2"));
        when(chart.getDailyCandles("005930", 200, "p2")).thenReturn(new TossCandlePage(List.of(
                candle(LocalDate.of(2024, 1, 2), "6"), candle(START.minusDays(1), "5")), "p3"));

        var result = collector.sync("005930", false, START, CUTOFF);

        // 기준일 다음 날(아직 확정 안 됨)과 시작일 이전은 버리고, 시작일 이전이 나오면 더 내려가지 않습니다.
        assertThat(result.savedRows()).isEqualTo(3);
        assertThat(result.earliestTradeDate()).isEqualTo(LocalDate.of(2024, 1, 2));
        verify(chart, never()).getDailyCandles(eq("005930"), anyInt(), eq("p3"));
        assertThat(savedRows()).allSatisfy(r -> assertThat(r.adjusted()).isTrue());
    }

    @Test
    void incrementalSyncSavesOnlyNewDaysWhenOverlapMatches() {
        LocalDate last = LocalDate.of(2026, 12, 4);
        when(mapper.findLastTradeDate("KR", "005930")).thenReturn(last);
        when(chart.getDailyCandles(eq("005930"), anyInt(), isNull())).thenReturn(new TossCandlePage(List.of(
                candle(CUTOFF, "102"), candle(last, "101"), candle(LocalDate.of(2026, 12, 3), "100")), null));
        when(mapper.findRange(eq("KR"), eq("005930"), any(), any())).thenReturn(List.of(
                stored(LocalDate.of(2026, 12, 3), "100.00000000"), stored(last, "101")));

        var result = collector.sync("005930", false, START, CUTOFF);

        assertThat(result.reloaded()).isFalse();
        assertThat(result.savedRows()).isEqualTo(1);
        assertThat(savedRows()).extracting(DailyCandle::tradeDate).containsExactly(CUTOFF);
        verify(mapper, never()).deleteSymbol(any(), any());
    }

    @Test
    void changedAdjustedCloseTriggersFullReload() {
        LocalDate last = LocalDate.of(2026, 12, 4);
        when(mapper.findLastTradeDate("KR", "005930")).thenReturn(last);
        when(chart.getDailyCandles(eq("005930"), anyInt(), isNull())).thenReturn(new TossCandlePage(List.of(
                candle(CUTOFF, "51"), candle(last, "50.5")), null));
        when(mapper.findRange(eq("KR"), eq("005930"), any(), any())).thenReturn(List.of(stored(last, "101")));

        var result = collector.sync("005930", false, START, CUTOFF);

        assertThat(result.reloaded()).isTrue();
        verify(mapper).deleteSymbol("KR", "005930");
    }

    @Test
    void upToDateSymbolMakesNoCall() {
        when(mapper.findLastTradeDate("KR", "005930")).thenReturn(CUTOFF);
        assertThat(collector.sync("005930", false, START, CUTOFF).savedRows()).isZero();
        verifyNoInteractions(chart);
    }

    @Test
    void invalidCandlesAreSkippedAndCounted() {
        when(mapper.findLastTradeDate("KR", "KOSPI")).thenReturn(null);
        when(chart.getIndexDailyCandles("KOSPI", 200, null)).thenReturn(new TossCandlePage(List.of(
                candle(CUTOFF, "2500"), candle(CUTOFF.minusDays(1), "0")), null));

        var result = collector.sync("KOSPI", true, START, CUTOFF);

        assertThat(result.savedRows()).isEqualTo(1);
        assertThat(result.invalidRows()).isEqualTo(1);
        assertThat(savedRows()).allSatisfy(r -> {
            assertThat(r.isIndex()).isTrue();
            assertThat(r.adjusted()).isFalse();
        });
    }
}
