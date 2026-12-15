package org.shaloman.pj.engine;

import java.util.List;

/**
 * 전략 설정 schemaVersion 1입니다(docs/설계/04-backtest.md 9절). DB {@code aim_strategy.config_json}을 읽어 만듭니다.
 * <p>
 * 단위 규칙: 비율은 소수(0.003 = 0.3%), {@code exit}의 {@code ...Pct} 값만 퍼센트 숫자(7 = 7%, 0이면 손절 없음),
 * 슬리피지는 bp(1bp = 0.01%), 금액은 원입니다.
 * 이 객체는 {@link StrategyConfigValidator}가 범위를 모두 검사한 뒤에만 만들어지므로 엔진은 값을 다시 검사하지 않습니다.
 *
 * @param schemaVersion              설정 형식 버전. 지금은 1만 허용
 * @param market                     시장. 지금은 KR(한국)만
 * @param rebalanceEveryTradingDays  며칠(거래일)마다 매수·매도를 판단할지. 예: 3이면 3거래일마다
 * @param universe                   후보 종목 고르기 규칙(U1·U2·U4)
 * @param trend                      추세 조건(T1 시장·T2 종목). 오름세일 때만 새로 사기 위한 조건
 * @param entry                      매수 신호 규칙(B1·B2·B4·B1+B2)
 * @param exit                       매도 규칙(S1 보유 기간·S3 손절·S4 최고가 대비 하락·S5 목표 수익·S6 순위 교체)
 * @param sizing                     자금 배분 규칙(M2 변동성 반비례)
 * @param costs                      수수료·세금·슬리피지
 */
public record StrategyConfig(int schemaVersion, String market, int rebalanceEveryTradingDays,
                             Universe universe, Trend trend, Entry entry, Exit exit, Sizing sizing, Costs costs) {

    /**
     * 후보 종목 고르기 규칙.
     *
     * @param liquidityLookbackDays  평균 거래대금을 계산할 최근 거래일 수(U1)
     * @param minAvgTradingValueKrw  평균 거래대금 하한(원). 이보다 적게 거래되는 종목은 사고팔기 어려워 뺌(U1)
     * @param volatilityLookbackDays 변동성(일간 수익률 표준편차)을 계산할 거래일 수(U2)
     * @param universeSize           변동성 상위 몇 종목을 후보로 남길지(U2)
     * @param excludeZeroVolumeDays  최근 기간에 거래량 0인 날(거래정지 등)이 있으면 뺄지(U4)
     * @param maxPriceKrw            1주 가격 상한(원, 판단일 종가). 이보다 비싼 종목은 뺌(U5). 0이면 상한 없음.
     *                               수정주가로 비교하므로 나중에 액면분할한 종목은 당시 실제 가격보다 싸게 보일 수 있음
     * @param liquidityTopCount      평균 거래대금 상위 몇 종목(인기 종목)만 남긴 뒤 변동성 순위를 매길지(U6). 0이면 쓰지 않음
     * @param symbols                지정 종목 코드(U7). 비어 있지 않으면 이 종목들만 후보로 보고 나머지 규칙을 그대로 적용
     * @param exchange               거래소 한정(U8): KOSPI 또는 KOSDAQ. 빈 문자열이면 둘 다
     */
    public record Universe(int liquidityLookbackDays, double minAvgTradingValueKrw, int volatilityLookbackDays,
                           int universeSize, boolean excludeZeroVolumeDays, double maxPriceKrw,
                           int liquidityTopCount, List<String> symbols, String exchange) {}

    /**
     * 추세 조건. 신규 매수에만 적용하며 매도·손절과 수동 주문에는 영향이 없습니다. 0이면 그 조건을 쓰지 않습니다.
     *
     * @param marketMaDays 시장 추세(T1): KOSPI 종가가 최근 이 거래일 수의 평균 종가보다 높은 판단일에만 매수
     * @param symbolMaDays 종목 추세(T2): 종목 종가가 자기 최근 이 거래일 수의 평균 종가보다 높을 때만 매수
     */
    public record Trend(int marketMaDays, int symbolMaDays) {
        /** 두 조건 모두 사용 안 함. 설정에 trend가 없는 기존 버전의 값입니다. */
        public static final Trend NONE = new Trend(0, 0);
    }

    /**
     * 매수 신호 규칙. type별로 쓰는 값만 의미가 있고 나머지는 0입니다.
     *
     * @param type             신호 종류
     * @param lookbackDays     모멘텀: 최근 몇 거래일 수익률을 볼지(B1)
     * @param breakoutDays     돌파: 최근 몇 거래일 고점을 넘었는지 볼지(B2)
     * @param volumeMultiplier 돌파: 오늘 거래량이 평균의 몇 배 이상이어야 하는지(B2)
     * @param rsiPeriod        과매도: RSI 계산 기간(B4)
     * @param rsiThreshold     과매도: RSI가 이 값보다 낮으면 매수 신호(B4)
     */
    public record Entry(EntryType type, int lookbackDays, int breakoutDays, double volumeMultiplier,
                        int rsiPeriod, double rsiThreshold) {}

    /**
     * 매도 규칙.
     *
     * @param holdTradingDays 매수 후 이 거래일 수가 지나면 다음 판단일에 판다(S1). 0이면 기간 제한 없음
     * @param stopLossPct     매수가 대비 이 퍼센트 이상 떨어지면 장중에 손절(S3). 0이면 손절 안 함
     * @param trailingStopPct 보유 기간이 찼을 때 상승 중(종가 > 매수가)이면 팔지 않고 계속 보유하다가, 매수 후 최고가에서
     *                        이 퍼센트 이상 내려오면 장중에 판다(S4). 0이면 쓰지 않고 보유 기간이 차면 무조건 판다
     * @param takeProfitPct   매수가 대비 이 퍼센트 이상 오르면 장중에 판다(S5 목표 수익). 0이면 쓰지 않음
     * @param sellWhenOutOfRank 판단일에 매수 순위 상위 maxPositions 밖으로 나간 보유 종목만 팔고, 안에 있으면 계속 보유(S6 순위 교체)
     */
    public record Exit(int holdTradingDays, double stopLossPct, double trailingStopPct, double takeProfitPct,
                       boolean sellWhenOutOfRank) {}

    /**
     * 자금 배분 규칙.
     *
     * @param type              배분 방식. INVERSE_VOLATILITY(M2 변동성 반비례) 또는 EQUAL_WEIGHT(M1 같은 금액)
     * @param maxPositions      동시에 보유할 최대 종목 수
     * @param maxPositionWeight 한 종목 최대 비중(총자산 대비 소수)
     * @param minimumCashRatio  항상 남겨 둘 현금 비율(총자산 대비 소수)
     */
    public record Sizing(String type, int maxPositions, double maxPositionWeight, double minimumCashRatio) {}

    /**
     * 거래 비용. 실제 요율은 사용자가 확인해 넣습니다.
     *
     * @param commissionRate    매수·매도 수수료율(소수)
     * @param sellTaxRateKospi  코스피 매도 세율(소수, 농어촌특별세 포함)
     * @param sellTaxRateKosdaq 코스닥 매도 세율(소수)
     * @param slippageBps       슬리피지(bp). 시가 체결이 실제로는 이만큼 불리하다고 가정
     */
    public record Costs(double commissionRate, double sellTaxRateKospi, double sellTaxRateKosdaq, double slippageBps) {
        /** 비용 0. 백테스트 민감도(비용이 결과에 얼마나 영향을 주는지)용. */
        public static final Costs ZERO = new Costs(0, 0, 0, 0);

        /** 모든 비용에 factor를 곱한 사본. 민감도의 "비용 2배"는 scaled(2)입니다. */
        public Costs scaled(double factor) {
            return new Costs(commissionRate * factor, sellTaxRateKospi * factor, sellTaxRateKosdaq * factor, slippageBps * factor);
        }
    }

    /** 매수 신호 종류: B1 모멘텀, B2 돌파, B4 RSI 과매도, B1과 B2를 모두 만족, B6 평균 거래대금 순위(조건 없이 큰 순서). */
    public enum EntryType { MOMENTUM, BREAKOUT, OVERSOLD_RSI, MOMENTUM_AND_BREAKOUT, LIQUIDITY_RANK }

    /**
     * 첫 판단에 필요한 과거 거래일 수입니다. 데이터는 시작일보다 이만큼 앞에서부터 읽습니다.
     * 지표마다 필요한 기간 중 가장 긴 것에, 수익률 계산용 하루(+1)와 여유 5일을 더합니다.
     */
    public int warmupDays() {
        int need = Math.max(universe.liquidityLookbackDays(), universe.volatilityLookbackDays() + 1);
        need = Math.max(need, Math.max(trend.marketMaDays(), trend.symbolMaDays()));
        need = switch (entry.type()) {
            case MOMENTUM -> Math.max(need, entry.lookbackDays() + 1);
            case BREAKOUT -> Math.max(need, entry.breakoutDays() + 1);
            case OVERSOLD_RSI -> Math.max(need, entry.rsiPeriod() + 1);
            case MOMENTUM_AND_BREAKOUT -> Math.max(need, Math.max(entry.lookbackDays(), entry.breakoutDays()) + 1);
            case LIQUIDITY_RANK -> need;  // 거래대금은 종목 선정 단계에서 이미 계산
        };
        return need + 5;
    }

    /** 비용만 바꾼 사본. 백테스트 비용 설정(0·기본·2배)을 적용할 때 씁니다. */
    public StrategyConfig withCosts(Costs newCosts) {
        return new StrategyConfig(schemaVersion, market, rebalanceEveryTradingDays, universe, trend, entry, exit, sizing, newCosts);
    }
}
