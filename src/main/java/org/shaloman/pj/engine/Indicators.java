package org.shaloman.pj.engine;

/**
 * 엔진에서 쓰는 지표 계산 모음입니다. 입력은 오래된 것부터 정렬된 일봉 배열이며,
 * 항상 배열의 끝(가장 최근)에서부터 필요한 개수만 씁니다. 개수가 충분한지는 호출하는 쪽이 보장합니다.
 */
public final class Indicators {
    private Indicators() {}

    /**
     * 변동성: 마지막 n개 일간 수익률(오늘 종가 ÷ 어제 종가 − 1)의 표본 표준편차입니다.
     * 수익률 n개를 만들려면 일봉이 n+1개 필요합니다.
     *
     * @param bars 일봉(n+1개 이상)
     * @param n    수익률 개수
     * @return 표준편차(소수, 예: 0.03 = 하루 3% 정도 흔들림)
     */
    public static double volatility(Bar[] bars, int n) {
        int start = bars.length - n;
        double sum = 0, sumSq = 0;
        for (int i = start; i < bars.length; i++) {
            double r = bars[i].close() / bars[i - 1].close() - 1;
            sum += r;
            sumSq += r * r;
        }
        double mean = sum / n;
        // 표본 분산 = (Σr² − n·평균²) ÷ (n − 1). 부동소수 오차로 아주 작은 음수가 나올 수 있어 0으로 막음
        double var = (sumSq - n * mean * mean) / Math.max(1, n - 1);
        return Math.sqrt(Math.max(0, var));
    }

    /** 추세: 마지막 종가가 최근 n개 종가의 평균(이동평균, 오늘 포함)보다 높으면 true. 일봉 n개 이상이 필요합니다. */
    public static boolean aboveAverage(Bar[] bars, int n) {
        double sum = 0;
        for (int i = bars.length - n; i < bars.length; i++) sum += bars[i].close();
        return bars[bars.length - 1].close() > sum / n;
    }

    /**
     * 마지막 n개 일봉의 평균 거래대금(원)입니다. 거래대금은 종가 × 거래량으로 근사합니다
     * (토스 일봉에 거래대금 필드가 없어서).
     */
    public static double avgTradingValue(Bar[] bars, int n) {
        double sum = 0;
        for (int i = bars.length - n; i < bars.length; i++) sum += bars[i].close() * bars[i].volume();
        return sum / n;
    }

    /**
     * RSI(period): 최근 period개 일간 가격 변화 중 상승분 합 ÷ 하락분 합(RS)으로 0~100 값을 만듭니다.
     * 평균은 단순 평균(Cutler 방식)이라 와일더 방식(지수 평활)과 값이 조금 다를 수 있습니다.
     * 낮을수록 최근에 많이 떨어진 것(과매도)입니다.
     *
     * @param bars   일봉(period+1개 이상)
     * @param period 기간
     * @return RSI. 하락이 전혀 없으면 100, 변화가 전혀 없으면 50
     */
    public static double rsi(Bar[] bars, int period) {
        double gain = 0, loss = 0;
        for (int i = bars.length - period; i < bars.length; i++) {
            double d = bars[i].close() - bars[i - 1].close();
            if (d > 0) gain += d; else loss -= d;  // loss는 양수로 모음
        }
        if (loss == 0) return gain == 0 ? 50 : 100;
        double rs = gain / loss;
        return 100 - 100 / (1 + rs);
    }
}
