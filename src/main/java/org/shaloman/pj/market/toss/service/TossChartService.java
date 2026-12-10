package org.shaloman.pj.market.toss.service;

import org.shaloman.pj.market.toss.TossCandlePage;
import org.shaloman.pj.market.toss.client.TossApiClient;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 종목 일봉(`/api/v1/candles`)과 지수 일봉(`/api/v1/market-indicators/{symbol}/candles`)을 조회하는 읽기 전용 어댑터입니다. */
@Service
public class TossChartService {
    public static final int MAX_COUNT = 200;
    private static final Pattern SYMBOL_PATTERN = Pattern.compile("[A-Za-z0-9.-]+");
    /** 지수 일봉에 쓰는 시장 지표 심볼. 토스 문서의 지원 목록 중 비교 기준으로 쓰는 것만 허용합니다. */
    private static final Set<String> INDEX_SYMBOLS = Set.of("KOSPI", "KOSDAQ");
    private final TossApiClient client;

    public TossChartService(TossApiClient client) {
        this.client = client;
    }

    /** 수정주가 일봉을 최신순으로 count개 받습니다. before가 있으면 그 시각 이전(포함) 구간입니다. */
    public TossCandlePage getDailyCandles(String symbol, int count, String before) {
        if (symbol == null || !SYMBOL_PATTERN.matcher(symbol).matches()) {
            throw new IllegalArgumentException("종목 심볼은 영문, 숫자, 점, 하이픈만 사용할 수 있습니다.");
        }
        Map<String, String> query = query(count, before);
        query.put("adjusted", "true");
        query.put("symbol", symbol);
        return TossCandleParser.parse(client.get("/api/v1/candles", query, null));
    }

    /** KOSPI·KOSDAQ 지수 일봉을 최신순으로 받습니다. */
    public TossCandlePage getIndexDailyCandles(String indexSymbol, int count, String before) {
        if (!INDEX_SYMBOLS.contains(indexSymbol)) {
            throw new IllegalArgumentException("지원하는 지수는 KOSPI, KOSDAQ입니다.");
        }
        return TossCandleParser.parse(client.get("/api/v1/market-indicators/" + indexSymbol + "/candles", query(count, before), null));
    }

    private Map<String, String> query(int count, String before) {
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("캔들 개수는 1~200이어야 합니다.");
        }
        Map<String, String> query = new LinkedHashMap<>();
        query.put("interval", "1d");
        query.put("count", Integer.toString(count));
        if (before != null) query.put("before", normalizeBefore(before));
        return query;
    }

    /**
     * nextBefore를 UTC(`Z`) 표기로 바꿉니다. 같은 시각이며, 쿼리에서 `+`가 공백으로 해석되는 문제를 피합니다.
     * 해석할 수 없는 값은 그대로 넘깁니다.
     */
    static String normalizeBefore(String before) {
        try {
            return OffsetDateTime.parse(before).withOffsetSameInstant(ZoneOffset.UTC).toInstant().toString();
        } catch (DateTimeParseException exception) {
            return before;
        }
    }
}
