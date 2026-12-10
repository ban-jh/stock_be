package org.shaloman.pj.market.toss.service;

import org.junit.jupiter.api.Test;
import org.shaloman.pj.market.toss.TossCandlePage;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TossCandleParserTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void parsesCandlesAndNextBefore() {
        TossCandlePage page = TossCandleParser.parse(json.readTree("""
                {"result":{"candles":[
                  {"timestamp":"2026-12-07T00:00:00+09:00","openPrice":"100","highPrice":"110","lowPrice":"95","closePrice":"105","volume":"1234","currency":"KRW"},
                  {"timestamp":"2026-12-04T00:00:00+09:00","openPrice":99.5,"highPrice":101,"lowPrice":98,"closePrice":100,"volume":10}
                ],"nextBefore":"2026-12-03T00:00:00+09:00"}}"""));
        assertThat(page.candles()).hasSize(2);
        assertThat(page.candles().get(0).tradeDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(page.candles().get(0).closePrice()).isEqualByComparingTo("105");
        assertThat(page.candles().get(1).openPrice()).isEqualByComparingTo(new BigDecimal("99.5"));
        assertThat(page.candles().get(1).currency()).isNull();
        assertThat(page.nextBefore()).isEqualTo("2026-12-03T00:00:00+09:00");
    }

    @Test
    void utcTimestampIsConvertedToKstTradeDate() {
        // KST 자정 = 전날 15:00 UTC. 날짜만 자르면 하루 어긋납니다.
        assertThat(TossCandleParser.tradeDate("2026-12-06T15:00:00Z")).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(TossCandleParser.tradeDate("2026-12-07")).isEqualTo(LocalDate.of(2026, 12, 7));
    }

    @Test
    void lastPageHasNullNextBeforeAndMissingVolumeIsZero() {
        TossCandlePage page = TossCandleParser.parse(json.readTree("""
                {"result":{"candles":[{"timestamp":"2026-12-07T00:00:00+09:00","openPrice":1,"highPrice":1,"lowPrice":1,"closePrice":1}],"nextBefore":null}}"""));
        assertThat(page.nextBefore()).isNull();
        assertThat(page.candles().get(0).volume()).isZero();
    }

    @Test
    void rejectsMissingPriceOrWrongShape() {
        assertThatThrownBy(() -> TossCandleParser.parse(json.readTree("""
                {"result":{"candles":[{"timestamp":"2026-12-07T00:00:00+09:00","openPrice":1,"highPrice":1,"lowPrice":1}]}}""")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closePrice");
        assertThatThrownBy(() -> TossCandleParser.parse(json.readTree("{\"result\":[]}")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void beforeIsSentAsUtcWithoutPlusSign() {
        assertThat(TossChartService.normalizeBefore("2026-03-25T09:00:00+09:00")).isEqualTo("2026-03-25T00:00:00Z");
        assertThat(TossChartService.normalizeBefore("not-a-date")).isEqualTo("not-a-date");
    }
}
