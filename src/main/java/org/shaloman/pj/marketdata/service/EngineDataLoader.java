package org.shaloman.pj.marketdata.service;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.shaloman.pj.engine.Bar;
import org.shaloman.pj.engine.SymbolSeries;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 저장된 일봉을 엔진 입력(SymbolSeries)으로 읽습니다. 백테스트와 PAPER가 함께 씁니다.
 * 수십만 행을 읽으므로 MyBatis 객체 대신 JDBC로 한 줄씩 받아 바로 변환합니다.
 */
@Service
public class EngineDataLoader {
    /** 비교 기준이자 거래일 달력으로 쓰는 지수. */
    public static final String BENCHMARK = "KOSPI";

    private final JdbcTemplate jdbc;

    public EngineDataLoader(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /**
     * 상장 보통주(KOSPI·KOSDAQ) 목록: 심볼 → 시장. 종목 마스터를 수집한 날 기준입니다.
     *
     * @param excludeSuspendedNow true면 지금 거래정지인 종목을 뺍니다(PAPER용). 백테스트는 과거 시점에 알 수 없던
     *                            정보이므로 false로 부르고, 대신 그날 일봉 유무로 거릅니다.
     */
    public Map<String, String> commonStocks(boolean excludeSuspendedNow) {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT symbol, exchange_code FROM aim_stock_master WHERE market_code='KR' AND exchange_code IN ('KOSPI','KOSDAQ')"
                + " AND listing_status='ACTIVE' AND security_type='STOCK' AND common_share=TRUE"
                + (excludeSuspendedNow ? " AND COALESCE(trading_suspended,FALSE)=FALSE" : "") + " ORDER BY symbol",
                rs -> { out.put(rs.getString(1), rs.getString(2)); });
        return out;
    }

    /** 지수 종가(날짜 오름차순). 이 날짜 목록이 거래일 달력이 됩니다. from~to 포함. */
    public Map<LocalDate, Double> indexCloses(String index, LocalDate from, LocalDate to) {
        Map<LocalDate, Double> out = new LinkedHashMap<>();
        jdbc.query("SELECT trade_date, close_price FROM aim_daily_candle WHERE market_code='KR' AND symbol=? AND is_index=TRUE"
                + " AND trade_date BETWEEN ? AND ? ORDER BY trade_date",
                rs -> { out.put(rs.getDate(1).toLocalDate(), rs.getDouble(2)); }, index, Date.valueOf(from), Date.valueOf(to));
        return out;
    }

    /**
     * 시장 추세 조건용 KOSPI 일봉. 종가만 쓰므로 시가·고가·저가도 종가로 채우고 거래량은 0입니다(체결에는 쓰지 않음).
     */
    public SymbolSeries marketSeries(LocalDate from, LocalDate to) {
        List<Bar> bars = new ArrayList<>();
        indexCloses(BENCHMARK, from, to).forEach((d, c) -> bars.add(new Bar(d, c, c, c, c, 0)));
        return new SymbolSeries(BENCHMARK, BENCHMARK, bars);
    }

    /**
     * day 이전(미포함) 거래일 중 n번째 앞 날짜입니다. 지표 준비 구간 시작일을 정할 때 씁니다.
     * 데이터가 n일보다 모자라면 있는 것 중 가장 오래된 날, 하나도 없으면 day.
     */
    public LocalDate tradingDaysBefore(LocalDate day, int n) {
        List<LocalDate> dates = jdbc.queryForList("SELECT trade_date FROM aim_daily_candle WHERE market_code='KR' AND symbol=? AND is_index=TRUE"
                + " AND trade_date < ? ORDER BY trade_date DESC LIMIT ?", LocalDate.class, BENCHMARK, Date.valueOf(day), n);
        return dates.isEmpty() ? day : dates.get(dates.size() - 1);
    }

    /**
     * 종목 일봉. symbols에 있는 종목만, from~to 포함. 일봉이 하나도 없는 종목은 빠집니다.
     * 기간 전체 행을 한 번에 순서대로 받아(fetchSize 5000으로 스트리밍) 종목별로 모읍니다.
     *
     * @param symbols 종목코드 → 시장(KOSPI/KOSDAQ)
     */
    public List<SymbolSeries> series(Map<String, String> symbols, LocalDate from, LocalDate to) {
        Map<String, List<Bar>> bars = new LinkedHashMap<>();
        jdbc.query(con -> {
            var ps = con.prepareStatement("SELECT symbol, trade_date, open_price, high_price, low_price, close_price, volume"
                    + " FROM aim_daily_candle WHERE market_code='KR' AND is_index=FALSE AND trade_date BETWEEN ? AND ?"
                    + " ORDER BY symbol, trade_date");
            ps.setDate(1, Date.valueOf(from));
            ps.setDate(2, Date.valueOf(to));
            ps.setFetchSize(5000);
            return ps;
        }, rs -> {
            String symbol = rs.getString(1);
            if (!symbols.containsKey(symbol)) return;  // 대상 아닌 종목(우선주·ETF 등)은 건너뜀
            bars.computeIfAbsent(symbol, k -> new ArrayList<>()).add(new Bar(rs.getDate(2).toLocalDate(),
                    rs.getDouble(3), rs.getDouble(4), rs.getDouble(5), rs.getDouble(6), rs.getDouble(7)));
        });
        List<SymbolSeries> out = new ArrayList<>(bars.size());
        bars.forEach((symbol, list) -> out.add(new SymbolSeries(symbol, symbols.get(symbol), list)));
        return out;
    }

    /** 종목명(표시용). */
    public Map<String, String> names() {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT symbol, display_name FROM aim_stock_master WHERE market_code='KR'", rs -> { out.put(rs.getString(1), rs.getString(2)); });
        return out;
    }
}
