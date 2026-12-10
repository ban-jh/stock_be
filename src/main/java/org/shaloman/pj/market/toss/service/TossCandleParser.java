package org.shaloman.pj.market.toss.service;

import org.shaloman.pj.market.toss.TossCandlePage;
import org.shaloman.pj.market.toss.TossDailyCandle;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** 토스 캔들 응답(`result.candles`, `result.nextBefore`)을 내부 모델로 바꿉니다. 잘못된 응답은 예외로 거부합니다. */
final class TossCandleParser {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private TossCandleParser() {}

    static TossCandlePage parse(JsonNode response) {
        JsonNode result = response == null ? null : response.get("result");
        JsonNode candles = result == null ? null : result.get("candles");
        if (candles == null || !candles.isArray()) {
            throw new IllegalStateException("토스 캔들 응답의 result.candles가 목록 형식이 아닙니다.");
        }
        List<TossDailyCandle> rows = new ArrayList<>();
        for (JsonNode row : candles) {
            rows.add(new TossDailyCandle(
                    tradeDate(text(row, "timestamp")),
                    number(row, "openPrice", true), number(row, "highPrice", true),
                    number(row, "lowPrice", true), number(row, "closePrice", true),
                    number(row, "volume", false), optionalText(row, "currency")));
        }
        JsonNode next = result.get("nextBefore");
        String nextBefore = next == null || next.isNull() || next.asText().isBlank() ? null : next.asText();
        return new TossCandlePage(List.copyOf(rows), nextBefore);
    }

    /** 일봉 timestamp는 거래일 현지 자정입니다. 시간대가 붙어 있으면 KST로 바꿔 날짜만 씁니다. */
    static LocalDate tradeDate(String timestamp) {
        try {
            return OffsetDateTime.parse(timestamp).atZoneSameInstant(KST).toLocalDate();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(timestamp.length() >= 10 ? timestamp.substring(0, 10) : timestamp);
            } catch (DateTimeParseException exception) {
                throw new IllegalStateException("토스 캔들 응답의 timestamp 형식을 읽을 수 없습니다.");
            }
        }
    }

    private static String text(JsonNode row, String field) {
        String value = optionalText(row, field);
        if (value == null) throw new IllegalStateException("토스 캔들 응답에 필수 필드가 없습니다: " + field);
        return value;
    }

    private static String optionalText(JsonNode row, String field) {
        JsonNode value = row == null ? null : row.get(field);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }

    private static BigDecimal number(JsonNode row, String field, boolean required) {
        String value = optionalText(row, field);
        if (value == null) {
            if (required) throw new IllegalStateException("토스 캔들 응답에 필수 필드가 없습니다: " + field);
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("토스 캔들 응답의 숫자 형식이 올바르지 않습니다: " + field);
        }
    }
}
