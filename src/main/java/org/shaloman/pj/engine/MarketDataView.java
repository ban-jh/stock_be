package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 기준일(asOf)까지의 일봉만 보여 주는 창입니다. 엔진의 판단 코드는 이 클래스로만 데이터를 읽으므로
 * 기준일 이후(미래) 일봉에 접근할 수 없습니다. 백테스트가 실제보다 좋게 나오는 가장 흔한 원인(미래 정보 사용)을 구조로 막습니다.
 * <p>
 * 기준일은 {@link #moveTo}로 앞으로만 옮길 수 있습니다. 한 객체를 여러 스레드가 함께 쓰면 안 됩니다.
 */
public final class MarketDataView {
    /** 종목코드 → 일봉 묶음(읽기 전용). */
    private final Map<String, SymbolSeries> series;
    /** 지금 기준일. moveTo 전에는 null이며 그때는 어떤 데이터도 보이지 않습니다. */
    private LocalDate asOf;

    public MarketDataView(Collection<SymbolSeries> all) {
        Map<String, SymbolSeries> m = new LinkedHashMap<>();
        for (SymbolSeries s : all) m.put(s.symbol(), s);
        this.series = Collections.unmodifiableMap(m);
    }

    /**
     * 기준일을 옮깁니다.
     *
     * @throws IllegalStateException 이전 기준일보다 과거로 옮기려 할 때(처리 순서 오류를 바로 드러내려고)
     */
    public void moveTo(LocalDate date) {
        if (asOf != null && date.isBefore(asOf)) throw new IllegalStateException("기준일은 뒤로 갈 수 없습니다");
        this.asOf = date;
    }

    public LocalDate asOf() { return asOf; }
    /** 데이터가 있는 모든 종목코드. */
    public Collection<String> symbols() { return series.keySet(); }

    /** 종목의 시장(KOSPI/KOSDAQ). 데이터가 없는 종목이면 null. */
    public String exchange(String symbol) {
        SymbolSeries s = series.get(symbol);
        return s == null ? null : s.exchange();
    }

    /** 기준일 당일 일봉. 그날 거래가 없으면(거래정지 등) 비어 있습니다. 체결·손절 판단에 씁니다. */
    public Optional<Bar> today(String symbol) {
        SymbolSeries s = series.get(symbol);
        if (s == null || asOf == null) return Optional.empty();
        int i = s.lastIndexOnOrBefore(asOf);
        return i >= 0 && s.get(i).date().equals(asOf) ? Optional.of(s.get(i)) : Optional.empty();
    }

    /**
     * 기준일 이하 마지막 종가. 보유 평가용이며, 오늘 거래가 없던 종목은 가장 최근 종가로 평가합니다.
     */
    public Optional<Double> lastClose(String symbol) {
        SymbolSeries s = series.get(symbol);
        if (s == null || asOf == null) return Optional.empty();
        int i = s.lastIndexOnOrBefore(asOf);
        return i >= 0 ? Optional.of(s.get(i).close()) : Optional.empty();
    }

    /**
     * 기준일에 끝나는 최근 count개 일봉(오래된 것부터)입니다. 지표 계산용입니다.
     *
     * @return 기준일 당일 일봉이 없거나(그날 거래 없음 → 판단 대상 아님) 개수가 모자라면 null
     */
    public Bar[] window(String symbol, int count) {
        SymbolSeries s = series.get(symbol);
        if (s == null || asOf == null || count <= 0) return null;
        int end = s.lastIndexOnOrBefore(asOf);
        if (end < 0 || !s.get(end).date().equals(asOf) || end + 1 < count) return null;
        Bar[] out = new Bar[count];
        for (int k = 0; k < count; k++) out[k] = s.get(end - count + 1 + k);
        return out;
    }
}
