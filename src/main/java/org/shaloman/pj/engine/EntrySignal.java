package org.shaloman.pj.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 매수 신호를 판단하고 순위를 매깁니다(B1 모멘텀, B2 돌파, B4 RSI 과매도, B1+B2 결합).
 * 판단일 종가까지의 데이터만 봅니다({@link MarketDataView}). score가 높은 종목부터 빈자리만큼 삽니다.
 */
public final class EntrySignal {
    /**
     * 매수 신호 한 개.
     *
     * @param symbol    종목코드
     * @param score     순위 점수. 높을수록 먼저 삼
     * @param rationale 사람이 읽는 근거(예: "20일 수익률 12.30%"). 주문·체결 기록에 남깁니다
     */
    public record Signal(String symbol, double score, String rationale) {}

    private final StrategyConfig.Entry rule;

    public EntrySignal(StrategyConfig.Entry rule) { this.rule = rule; }

    /**
     * 후보 종목마다 신호를 판단해, 신호가 난 종목만 점수 높은 순으로 돌려줍니다.
     * 점수가 같으면 종목코드 순으로 정렬해 실행할 때마다 결과가 같게 합니다.
     */
    public List<Signal> signals(MarketDataView view, List<UniverseSelector.Pick> universe) {
        List<Signal> out = new ArrayList<>();
        for (UniverseSelector.Pick p : universe) {
            // B6 거래대금 순위: 신호 조건 없이 모두 통과시키고 평균 거래대금이 큰 순서로 정렬
            Signal s = rule.type() == StrategyConfig.EntryType.LIQUIDITY_RANK
                    ? new Signal(p.symbol(), p.avgTradingValue(), String.format(Locale.ROOT, "평균 거래대금 %.0f억 원", p.avgTradingValue() / 1e8))
                    : evaluate(view, p.symbol());
            if (s != null) out.add(s);
        }
        out.sort(Comparator.comparingDouble(Signal::score).reversed().thenComparing(Signal::symbol));
        return out;
    }

    /** 한 종목의 신호. 신호가 없거나 데이터가 모자라면 null. */
    Signal evaluate(MarketDataView view, String symbol) {
        return switch (rule.type()) {
            case LIQUIDITY_RANK -> throw new IllegalStateException("거래대금 순위는 signals()에서 처리합니다");
            case MOMENTUM -> momentum(view, symbol);
            case BREAKOUT -> breakout(view, symbol);
            case OVERSOLD_RSI -> oversold(view, symbol);
            case MOMENTUM_AND_BREAKOUT -> {
                // 둘 다 만족해야 신호. 순위는 모멘텀 점수로 매김
                Signal m = momentum(view, symbol);
                Signal b = m == null ? null : breakout(view, symbol);
                yield b == null ? null : new Signal(symbol, m.score(), m.rationale() + ", " + b.rationale());
            }
        };
    }

    /** B1 모멘텀: 최근 lookbackDays 거래일 수익률이 0보다 크면 신호, 수익률이 클수록 높은 순위. */
    private Signal momentum(MarketDataView view, String symbol) {
        Bar[] w = view.window(symbol, rule.lookbackDays() + 1);
        if (w == null) return null;
        double ret = w[w.length - 1].close() / w[0].close() - 1;
        if (!(ret > 0)) return null;  // NaN도 걸러지도록 !(>) 형태로 비교
        return new Signal(symbol, ret, String.format(Locale.ROOT, "%d일 수익률 %.2f%%", rule.lookbackDays(), ret * 100));
    }

    /**
     * B2 돌파: 오늘 종가가 직전 breakoutDays 거래일(오늘 제외)의 최고가보다 높고,
     * 오늘 거래량이 그 기간 평균 거래량 × volumeMultiplier 이상이면 신호. 고점을 많이 넘을수록 높은 순위.
     */
    private Signal breakout(MarketDataView view, String symbol) {
        Bar[] w = view.window(symbol, rule.breakoutDays() + 1);
        if (w == null) return null;
        Bar today = w[w.length - 1];
        double maxHigh = 0, volSum = 0;
        for (int i = 0; i < w.length - 1; i++) {  // 오늘(마지막)은 제외
            maxHigh = Math.max(maxHigh, w[i].high());
            volSum += w[i].volume();
        }
        double avgVol = volSum / rule.breakoutDays();
        if (!(today.close() > maxHigh) || today.volume() < avgVol * rule.volumeMultiplier()) return null;
        double gap = today.close() / maxHigh - 1;
        return new Signal(symbol, gap, String.format(Locale.ROOT, "%d일 고점 돌파 %.2f%%, 거래량 %.1f배",
                rule.breakoutDays(), gap * 100, avgVol > 0 ? today.volume() / avgVol : 0));
    }

    /** B4 과매도: RSI(rsiPeriod)가 rsiThreshold보다 낮으면 신호. RSI가 낮을수록 높은 순위(점수 = −RSI). */
    private Signal oversold(MarketDataView view, String symbol) {
        Bar[] w = view.window(symbol, rule.rsiPeriod() + 1);
        if (w == null) return null;
        double rsi = Indicators.rsi(w, rule.rsiPeriod());
        if (!(rsi < rule.rsiThreshold())) return null;
        return new Signal(symbol, -rsi, String.format(Locale.ROOT, "RSI(%d) %.1f", rule.rsiPeriod(), rsi));
    }
}
