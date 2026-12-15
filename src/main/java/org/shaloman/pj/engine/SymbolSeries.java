package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.List;

/**
 * 한 종목의 일봉 묶음입니다(날짜 오름차순). 3년치 약 2,600종목을 메모리에 올리므로 리스트 대신 배열로 둡니다.
 * 기준일 이후 데이터를 막는 일은 {@link MarketDataView}가 맡고, 이 클래스는 저장과 날짜 검색만 합니다.
 */
public final class SymbolSeries {
    private final String symbol;
    /** KOSPI 또는 KOSDAQ. 매도 세율 선택과 유니버스 필터에 씁니다. */
    private final String exchange;
    private final Bar[] bars;

    /**
     * @param sortedBars 날짜 오름차순 일봉. 같은 날짜가 두 번 있거나 순서가 틀리면 예외(데이터 오류를 일찍 발견하려고)
     */
    public SymbolSeries(String symbol, String exchange, List<Bar> sortedBars) {
        this.symbol = symbol;
        this.exchange = exchange;
        this.bars = sortedBars.toArray(Bar[]::new);
        for (int i = 1; i < bars.length; i++) {
            if (!bars[i].date().isAfter(bars[i - 1].date())) {
                throw new IllegalArgumentException(symbol + " 일봉 날짜가 오름차순이 아닙니다");
            }
        }
    }

    public String symbol() { return symbol; }
    public String exchange() { return exchange; }
    /** 일봉 개수. */
    public int size() { return bars.length; }
    /** i번째 일봉(0부터). */
    public Bar get(int i) { return bars[i]; }

    /**
     * date와 같거나 그 이전인 마지막 일봉 위치를 이진 탐색으로 찾습니다.
     *
     * @return 위치(0부터). date 이전 일봉이 하나도 없으면 -1
     */
    public int lastIndexOnOrBefore(LocalDate date) {
        int lo = 0, hi = bars.length - 1, found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (bars[mid].date().isAfter(date)) hi = mid - 1;  // 너무 늦음 → 왼쪽 절반
            else { found = mid; lo = mid + 1; }                // 후보 기록 후 더 늦은 날이 있는지 오른쪽 탐색
        }
        return found;
    }
}
