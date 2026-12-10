package org.shaloman.pj.marketdata.service;

import org.junit.jupiter.api.Test;
import org.shaloman.pj.market.toss.exception.TossApiException;
import org.shaloman.pj.market.toss.service.TossStockInfoService;
import org.shaloman.pj.marketdata.domain.CollectionStatus;
import org.shaloman.pj.marketdata.domain.CollectionTarget;
import org.shaloman.pj.marketdata.mapper.StockMasterMapper;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarketDataCollectionServiceTest {
    private final TossStockInfoService stockInfo = mock(TossStockInfoService.class);
    private final StockMasterMapper stockMasterMapper = mock(StockMasterMapper.class);
    private final DailyCandleCollector collector = mock(DailyCandleCollector.class);
    private final AtomicLong sleptMillis = new AtomicLong();

    private MarketDataCollectionService service(List<Integer> waits) {
        MarketDataCollectionService service = new MarketDataCollectionService(stockInfo, stockMasterMapper, collector, 3, waits);
        service.setSleeper(sleptMillis::addAndGet); // 실제로 기다리지 않고 기다린 시간만 셉니다.
        return service;
    }

    private static TossApiException rateLimited() {
        return new TossApiException(429, "TOSS_RATE_LIMITED", "한도 초과", null);
    }

    private static CollectionStatus await(MarketDataCollectionService service) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            CollectionStatus status = service.latest();
            if (!"RUNNING".equals(status.state())) return status;
            Thread.sleep(25);
        }
        throw new AssertionError("수집 작업이 끝나지 않았습니다.");
    }

    @Test
    void waitsOnRateLimitAndResumesSameSymbol() throws Exception {
        when(stockMasterMapper.findCandleTargets()).thenReturn(List.of("005930", "000660"));
        when(collector.sync(eq("005930"), eq(false), any(), any()))
                .thenThrow(rateLimited()).thenThrow(rateLimited())
                .thenReturn(new DailyCandleCollector.SyncResult(10, 0, false, null));
        when(collector.sync(eq("000660"), eq(false), any(), any()))
                .thenReturn(new DailyCandleCollector.SyncResult(5, 0, false, null));
        MarketDataCollectionService service = service(List.of(1, 2, 5));

        service.start(Set.of(CollectionTarget.CANDLES));
        CollectionStatus status = await(service);

        assertThat(status.state()).isEqualTo("SUCCEEDED");
        assertThat(status.processedSymbols()).isEqualTo(2);
        assertThat(status.savedCandleRows()).isEqualTo(15);
        assertThat(status.rateLimitWaits()).isEqualTo(2);
        assertThat(status.waitingUntil()).isNull();
        assertThat(sleptMillis.get()).isEqualTo((1 + 2) * 60_000L);
        verify(collector, times(3)).sync(eq("005930"), eq(false), any(), any());
    }

    @Test
    void stopsWhenStillRateLimitedAfterLastWait() throws Exception {
        when(stockMasterMapper.findCandleTargets()).thenReturn(List.of("005930"));
        when(collector.sync(any(), anyBoolean(), any(), any())).thenThrow(rateLimited());
        MarketDataCollectionService service = service(List.of(1, 2));

        service.start(Set.of(CollectionTarget.CANDLES));
        CollectionStatus status = await(service);

        assertThat(status.state()).isEqualTo("FAILED");
        assertThat(status.message()).contains("TOSS_RATE_LIMITED");
        assertThat(status.rateLimitWaits()).isEqualTo(2);
        verify(collector, times(3)).sync(any(), anyBoolean(), any(), any());
    }

    @Test
    void authErrorStopsImmediatelyWithoutWaiting() throws Exception {
        when(stockMasterMapper.findCandleTargets()).thenReturn(List.of("005930"));
        when(collector.sync(any(), anyBoolean(), any(), any()))
                .thenThrow(new TossApiException(403, "TOSS_IP_NOT_ALLOWED", "IP"));
        MarketDataCollectionService service = service(List.of(1));

        service.start(Set.of(CollectionTarget.CANDLES));
        CollectionStatus status = await(service);

        assertThat(status.state()).isEqualTo("FAILED");
        assertThat(status.rateLimitWaits()).isZero();
        assertThat(sleptMillis.get()).isZero();
    }
}
