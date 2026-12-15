package org.shaloman.pj.market.toss.service;

import org.shaloman.pj.market.toss.TossListedStock;
import org.shaloman.pj.market.toss.TossStockDetail;
import org.shaloman.pj.market.toss.client.TossApiClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 전체 종목 목록(`/api/v1/stocks/all`)과 종목 정보(`/api/v1/stocks`)를 조회하는 읽기 전용 어댑터입니다. */
@Service
public class TossStockInfoService {
    public static final int MAX_SYMBOLS = 200;
    /** STOCK_ALL 그룹은 초당 1회라서 공용 간격(0.5초)과 별도로 1.1초 간격을 둡니다. */
    private static final long STOCK_ALL_INTERVAL_MILLIS = 1100;
    private static final Set<String> MARKETS = Set.of("KOSPI", "KOSDAQ");
    private static final Set<String> STATUSES = Set.of("SCHEDULED", "ACTIVE", "DELISTED");
    private final TossApiClient client;
    private long lastStockAllCallMillis;

    public TossStockInfoService(TossApiClient client) {
        this.client = client;
    }

    /** 시장·상장 상태별 전체 종목. 종목 유형은 모두 받습니다(보통주 필터는 수집 후 DB에서 적용). */
    public synchronized List<TossListedStock> listStocks(String market, String status) {
        if (!MARKETS.contains(market) || !STATUSES.contains(status)) {
            throw new IllegalArgumentException("지원하는 시장은 KOSPI·KOSDAQ, 상태는 SCHEDULED·ACTIVE·DELISTED입니다.");
        }
        waitStockAllInterval();
        JsonNode result = array(client.get("/api/v1/stocks/all", Map.of("market", market, "status", status), null));
        List<TossListedStock> rows = new ArrayList<>();
        for (JsonNode row : result) {
            rows.add(new TossListedStock(required(row, "symbol"), required(row, "name"), market, status,
                    required(row, "securityType"), bool(row.get("isCommonShare"))));
        }
        return List.copyOf(rows);
    }

    /** 최대 200개 종목의 상세 정보. 거래정지 여부는 koreanMarketDetail.krxTradingSuspended입니다. */
    public List<TossStockDetail> getStocks(List<String> symbols) {
        if (symbols.isEmpty() || symbols.size() > MAX_SYMBOLS) {
            throw new IllegalArgumentException("종목 정보는 한 번에 1~200개만 조회할 수 있습니다.");
        }
        JsonNode result = array(client.get("/api/v1/stocks", Map.of("symbols", String.join(",", symbols)), null));
        List<TossStockDetail> rows = new ArrayList<>();
        for (JsonNode row : result) {
            JsonNode kr = row.get("koreanMarketDetail");
            rows.add(new TossStockDetail(required(row, "symbol"), required(row, "name"), text(row, "market"),
                    text(row, "securityType"), bool(row.get("isCommonShare")), text(row, "status"),
                    kr == null || kr.isNull() ? null : bool(kr.get("krxTradingSuspended")),
                    decimal(text(row, "sharesOutstanding"))));
        }
        return List.copyOf(rows);
    }

    private void waitStockAllInterval() {
        long wait = lastStockAllCallMillis + STOCK_ALL_INTERVAL_MILLIS - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("토스 종목 목록 호출 대기 중 작업이 중단되었습니다.", exception);
            }
        }
        lastStockAllCallMillis = System.currentTimeMillis();
    }

    private static JsonNode array(JsonNode response) {
        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.isArray()) {
            throw new IllegalStateException("토스 종목 응답의 result가 목록 형식이 아닙니다.");
        }
        return result;
    }

    private static String required(JsonNode row, String field) {
        String value = text(row, field);
        if (value == null) throw new IllegalStateException("토스 종목 응답에 필수 필드가 없습니다: " + field);
        return value;
    }

    private static String text(JsonNode row, String field) {
        JsonNode value = row == null ? null : row.get(field);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }

    /** 문자열 숫자를 변환합니다. 값이 없거나 숫자가 아니면 null(임의 값으로 채우지 않음). */
    private static BigDecimal decimal(String value) {
        try {
            return value == null ? null : new BigDecimal(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Boolean bool(JsonNode value) {
        return value == null || value.isNull() ? null : value.asBoolean();
    }
}
