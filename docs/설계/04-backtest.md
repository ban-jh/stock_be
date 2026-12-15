# 3-1단계 설계: 전략·과거 데이터·백테스트

- 상태: 설계 초안 (구현 전)
- 작성일: 2026-12-08
- 관련 DDL: dbscript/02_schema_market_data.sql (개발용 MariaDB에 적용, 코드 미구현)

## 1. 목적

PAPER 실행(5·6단계)에 들어가기 전에, 사용자가 고른 매매 규칙이 **같은 기간 시장 지수를 그냥 보유한 것보다 나은지** 과거 데이터로 확인합니다. 백테스트 결과가 기준을 넘지 못하면 PAPER·실계좌 단계로 가지 않고 규칙을 다시 정합니다.

이 문서는 규칙의 **유형과 구조**를 정합니다. N일, 손절 비율 같은 숫자는 백테스트로 정하며, 특정 종목을 미리 고르지 않습니다.

## 2. 사용자 결정 사항 (2026-12-08, 설계 확정)

| 항목 | 결정 |
|---|---|
| 시장 | 한국(KOSPI·KOSDAQ)만 |
| 매매 주기 | 2~3거래일마다 판단 (일봉 기반) |
| 종목 선정 | U1 거래대금 하한 + U2 변동성 상위 + U4 위험 종목 제외 |
| 매수 | B1 모멘텀, B2 돌파, B4 과매도 반등 |
| 매도 | S1 보유 기간 + S3 손절 |
| 자금 배분 | M2 변동성 반비례 |
| 과거 일봉 수집 기간 | 최근 3년 (설계 확정 시 결정) |
| 수집 호출 간격 | 기존 토스 공용 간격 0.5초 유지. 최초 수집 약 1~1.5시간 |

### 매수 규칙 결합 방식

B1·B2는 "오르는 종목을 산다", B4는 "떨어진 종목을 산다"로 방향이 반대입니다. 세 조건을 동시에(AND) 요구하면 거의 매수가 일어나지 않습니다. 그래서 다음 순서로 진행합니다.

1. B1, B2, B4를 **각각 독립 전략**으로 백테스트합니다.
2. 같은 방향인 **B1+B2 AND 결합**(상승률 상위이면서 고점 돌파)을 추가로 시험합니다.
3. 결과를 비교한 뒤, 필요하면 **OR 결합**(어느 규칙이든 신호가 나면 매수, 자금은 규칙별로 나눔)을 시험합니다.

## 3. 데이터

### 3.1 출처: 토스증권 Open API (2026-12-08 공식 문서 확인)

| API | 용도 | 제한 |
|---|---|---|
| `GET /api/v1/stocks/all?market=KOSPI\|KOSDAQ` | 전체 종목 목록(종목 마스터). `securityType`, `commonShare`, `status` 필터 | `STOCK_ALL` 초당 1회, 하루 1회 조회 권장 |
| `GET /api/v1/stocks?symbols=` | 종목명, 상장 상태, 거래정지 여부 | 1회 200개 |
| `GET /api/v1/candles?symbol=&interval=1d&count=200&before=&adjusted=true` | 일봉. 최신순, `nextBefore`로 과거 방향 페이지 이동 | `MARKET_DATA_CHART` 초당 20회, 1회 200개 |
| `GET /api/v1/market-indicators/{symbol}/candles` | 지수 일봉(비교 기준용 KOSPI·KOSDAQ 지수) | `MARKET_INDICATOR_CHART` 초당 5회 |

- 일봉의 `timestamp`는 KST 기준 거래일 자정입니다. 저장할 때는 `trade_date`(DATE)로 변환합니다.
- `adjusted=true`(수정주가)가 기본입니다. 액면분할·증자 등이 생기면 **과거 가격 전체가 다시 계산되므로**, 수집기는 최근 구간을 다시 받아 저장값과 다르면 해당 종목 전체 이력을 다시 받습니다.
- 일봉의 과거 조회 기간 제한은 문서에 없습니다. 실제로 몇 년치가 오는지는 수집 단계에서 확인해 이 문서에 기록합니다.
- 실제 호출 한도는 응답의 `X-RateLimit-Limit` 헤더 값을 따릅니다. 현재 `TossRequestPacer`(기본 500ms 간격)를 유지하면 2,500종목 × 5년치(종목당 약 7회) 최초 수집에 약 2~3시간이 걸립니다. 일봉 수집 전용 간격 설정은 구현할 때 정합니다.

### 3.1.1 구현 메모 (2026-12-08)

- 응답 필드: 전체 종목 목록 항목은 `symbol`, `name`, `securityType`, `isCommonShare`, `isinCode`뿐이며 시장·상장 상태는 요청 조건(`market`, `status`)으로 정합니다. 거래정지는 `/stocks`의 `koreanMarketDetail.krxTradingSuspended`에만 있어 일봉 수집 대상(상장 보통주)만 200개씩 따로 조회합니다. 일봉 필드는 `timestamp`, `openPrice`, `highPrice`, `lowPrice`, `closePrice`, `volume`, `currency`, 페이지 이동은 `nextBefore`입니다. 지수 일봉에는 `currency`가 없어 KRW로 저장하고 `adjusted=false`, `is_index=true`로 둡니다.
- `before`는 `+09:00`의 `+`가 쿼리에서 공백으로 바뀌는 것을 피하려고 같은 시각의 UTC(`Z`) 표기로 바꿔 보냅니다. 실제 호출로 확인 전입니다.
- 오늘 일봉은 시간외·NXT 거래가 20:00까지 있어 KST 20:30 이후에만 저장합니다.
- 가격이 0 이하이거나 고가 < 저가인 일봉은 저장하지 않고 수를 셉니다.
- `STOCK_ALL`은 초당 1회라서 공용 0.5초 간격과 별도로 1.1초 간격을 둡니다.

### 3.2 데이터의 한계 (결과 해석에 반드시 반영)

- **생존 편향:** 상장폐지 종목은 일봉 API가 404를 반환합니다. 따라서 백테스트는 현재 살아 있는 종목만으로 돌아가고, 결과가 실제보다 좋게 나옵니다. 변동성 상위(U2) 종목은 상장폐지 비율이 높아 왜곡이 더 큽니다. `stocks/all?status=DELISTED`로 폐지 종목 수를 세어 결과 보고서에 함께 표시하고, 필요하면 다른 데이터 출처를 검토합니다.
- **2026-12-08 실제 수집 결과:** `stocks/all?status=DELISTED`가 KOSPI·KOSDAQ 모두 0건을 반환했습니다. 토스 목록으로는 상장폐지 종목 수를 셀 수 없으므로, 생존 편향의 크기는 결과 보고서에 "측정 불가(토스 미제공)"로 적고 다른 출처를 검토합니다. 같은 날 상장 종목은 KOSPI 2,491개(보통주 801), KOSDAQ 1,835개(보통주 1,813), 거래정지 보통주는 KOSPI 23개·KOSDAQ 84개였습니다.
- **관리종목 여부:** 토스 API 문서에서 관리종목·투자경고 표시 필드를 확인하지 못했습니다. U4는 우선 거래정지·우선주·ETF/ETN/리츠 등 비보통주 제외로 구현하고, 관리종목은 출처를 찾은 뒤 보강합니다.
- **과거 시점의 종목 상태:** 종목 마스터는 수집한 날 기준입니다. 과거 특정 날짜에 거래정지였는지는 일봉 거래량 0으로만 추정합니다.

## 4. 종목 선정 (유니버스)

매 판단일 t에, **t일 종가까지의 데이터만으로** 대상 종목을 다시 고릅니다.

| 기준 | 규칙 | 파라미터 |
|---|---|---|
| U4 | KOSPI·KOSDAQ 보통주(`securityType=STOCK`, `commonShare=true`), 상장 상태 ACTIVE, 최근 L일 중 거래량 0인 날 없음 | `excludeZeroVolumeDays` |
| U1 | 최근 L일 평균 거래대금(종가 × 거래량) ≥ 하한 | `liquidityLookbackDays`, `minAvgTradingValueKrw` |
| U2 | 위 조건을 통과한 종목 중 최근 V일 일간 수익률 표준편차 상위 K개 | `volatilityLookbackDays`, `universeSize` |

## 5. 매수 신호

판단은 t일 종가 이후에 하고, 주문은 **t+1일 시가**에 체결된 것으로 계산합니다(당일 종가를 보고 당일에 사는 미래 정보 사용을 막기 위함).

| 규칙 | 조건 | 순위 | 파라미터 |
|---|---|---|---|
| B1 모멘텀 | 최근 N일 수익률 > 0 | 수익률 높은 순 | `lookbackDays` |
| B2 돌파 | t일 종가 > 직전 N일(t일 제외) 최고가, 그리고 t일 거래량 ≥ 직전 N일 평균 × m | 돌파 폭 큰 순 | `breakoutDays`, `volumeMultiplier` |
| B4 과매도 | RSI(P) < 기준값 | RSI 낮은 순 | `rsiPeriod`, `rsiThreshold` |

신호 종목이 빈자리보다 많으면 순위대로 채웁니다. 이미 보유 중인 종목은 다시 사지 않습니다.

## 6. 매도

| 규칙 | 조건 | 체결 가격 |
|---|---|---|
| S3 손절 (우선) | 보유 중 어느 날이든 저가 ≤ 매수가 × (1 − Y%) | 손절가. 시가가 이미 손절가보다 낮으면(갭 하락) 그 날 시가 |
| S1 보유 기간 | 매수 후 H거래일이 지난 판단일 | 다음 날 시가 |

- 손절은 장중에 이루어진다고 가정합니다. 일봉만으로는 같은 날 고가와 저가 중 무엇이 먼저였는지 알 수 없어서, **항상 불리한 쪽(손절 먼저)**으로 계산합니다.
- 하한가로 거래가 막혀 실제로 팔 수 없었을 가능성은 일봉으로 판단할 수 없습니다. 하한가(전일 대비 −30% 부근) 마감일의 손절 체결은 결과 보고서에 따로 표시합니다.

## 7. 자금 배분 (M2 변동성 반비례)

- 최대 보유 종목 수 `maxPositions`, 최소 현금 비율 `minimumCashRatio`(기존 전략 설정 키 재사용).
- 새로 살 종목 i의 비중 ∝ 1 / σᵢ (σ: 최근 V일 일간 수익률 표준편차). 투자 가능 금액을 이 비율로 나누되, 한 종목 상한 `maxPositionWeight`를 넘지 않게 합니다.
- 주식 수는 정수로 내림하고, 남은 금액은 현금으로 둡니다.

## 8. 비용과 체결 모델

| 항목 | 처리 | 파라미터 |
|---|---|---|
| 매매 수수료 | 매수·매도 금액 × 비율 | `commissionRate` |
| 증권거래세 등 매도 세금 | 매도 금액 × 비율 (시장별) | `sellTaxRateKospi`, `sellTaxRateKosdaq` |
| 슬리피지 | 매수는 체결가를 올리고 매도는 내림 | `slippageBps` |

수수료·세율은 **토스증권과 세법의 현재 값을 확인해 설정에 넣습니다.** 코드에 숫자를 고정하지 않으며, 결과에는 사용한 값을 함께 저장합니다. 2~3일마다 매매하면 연 거래 횟수가 많아 비용이 수익에 큰 영향을 주므로, 비용 0 / 기본 / 2배 세 경우를 함께 돌려 민감도를 봅니다.

## 9. 전략 설정 JSON (aim_strategy.config_json)

```json
{
  "schemaVersion": 1,
  "market": "KR",
  "rebalanceEveryTradingDays": 2,
  "universe": {
    "liquidityLookbackDays": 20,
    "minAvgTradingValueKrw": 0,
    "volatilityLookbackDays": 20,
    "universeSize": 0,
    "excludeZeroVolumeDays": true
  },
  "entry": { "type": "MOMENTUM", "lookbackDays": 0 },
  "exit": { "holdTradingDays": 0, "stopLossPct": 0 },
  "sizing": { "type": "INVERSE_VOLATILITY", "maxPositions": 0, "maxPositionWeight": 0, "minimumCashRatio": 0 },
  "costs": { "commissionRate": 0, "sellTaxRateKospi": 0, "sellTaxRateKosdaq": 0, "slippageBps": 0 }
}
```

숫자 0은 자리 표시입니다. `entry.type`은 `MOMENTUM`(B1), `BREAKOUT`(B2), `OVERSOLD_RSI`(B4), `MOMENTUM_AND_BREAKOUT`(B1+B2)입니다. 서버는 `schemaVersion`별로 필수 키와 값 범위를 검증하고, 저장된 버전은 덮어쓰지 않습니다.

## 10. 백테스트 엔진 구조

5단계 PAPER 엔진과 같은 코드를 쓰도록 판단·주문·체결을 나눕니다.

| 구성요소 | 책임 | PAPER에서 재사용 |
|---|---|---|
| `MarketDataView` | 기준일 t까지의 일봉만 보여 줌 (미래 데이터 접근 차단) | 실시간 시세 구현으로 교체 |
| `UniverseSelector` | U1·U2·U4 적용 | 그대로 |
| `EntrySignal` | B1·B2·B4 계산과 순위 | 그대로 |
| `ExitRule` | S1·S3 판단 | 그대로 |
| `PositionSizer` | M2 비중과 주식 수 | 그대로 |
| `FillModel` | 시가·손절가 체결, 슬리피지 | PAPER 체결 시뮬레이터 |
| `CostModel` | 수수료·세금 | 그대로 |
| `Portfolio` | 현금·보유·평균단가 | 그대로 |
| `BacktestRunner` | 날짜 순회, 결과 기록 | 백테스트 전용 |

엔진은 DB와 토스 API를 직접 모르도록 만들어, 데이터만 넣으면 DB 없이 단위 테스트할 수 있게 합니다.

## 11. 결과와 지표

- 실행 기록 `aim_backtest_run`: 전략 코드·버전, 설정 JSON 사본, 기간, 비용 설정, 상태, 지표 JSON, 데이터 한계 메모(생존 편향 종목 수 등).
- 거래 기록 `aim_backtest_trade`, 일별 자산 `aim_backtest_equity`.
- 지표: 총수익률, 연환산 수익률, 최대 낙폭, 변동성, 샤프 비율, 승률, 평균 손익, 거래 횟수, 회전율, 비용 합계.
- 비교 기준: 같은 기간 KOSPI 지수 보유. KOSDAQ 종목 비중이 크면 KOSDAQ 지수도 함께 표시합니다.

## 12. 과최적화 방지

- 기간을 **앞 70% (규칙 조정용)**과 **뒤 30% (검증용)**으로 나눕니다. 검증 구간은 파라미터를 다 정한 뒤 한 번만 돌립니다.
- 파라미터 조합 수를 미리 제한하고, 시험한 조합 수를 결과에 기록합니다.
- 검증 구간에서도 비교 기준을 비용 차감 후 넘어야 PAPER 단계로 진행합니다.

## 13. 구현 순서

1. 종목 마스터와 KOSPI·KOSDAQ 지수 일봉 수집
2. 종목 일봉 수집기(최초 전체 수집, 매일 증분, 수정주가 변경 감지)와 수집 범위 확인
3. 엔진 핵심(`MarketDataView`, `Portfolio`, `FillModel`, `CostModel`)과 단위 테스트
4. U1·U2·U4, B1·B2·B4, S1·S3, M2
5. 결과 저장·지표·기준 비교 API (`POST /api/backtests`, `GET /api/backtests/{id}`)
6. 70/30 검증과 보고서

## 14. 미정 사항

- 실제 수수료·세율 값과 확인 일자
- 일봉 최초 수집 기간(최대 몇 년치가 오는지 확인 후)
- 관리종목 정보 출처
- 상장폐지 종목 데이터 보완 여부
- ~~백테스트 실행을 동기 API로 할지 비동기 작업으로 할지~~ → 2026-12-15 비동기로 구현(바꾸려면 사용자 결정, 05-user-decisions.md B4)

## 15. 구현 메모 (2026-12-15)

- 코드: `engine` 패키지(DB·Spring 없음). 하루 처리 `StrategyEngine.processDay`를 `BacktestRunner`와 PAPER(`trading.service.PaperRunService`)가 함께 씁니다. 10절의 `ExitRule`은 엔진 안 손절(`checkStops`)·보유 기간 매도(`decide`)로, `Portfolio`는 `EngineState`(현금·보유·대기 주문)로 구현했습니다.
- 하루 순서: ① 전날 정한 주문을 오늘 시가에 체결(매도 먼저, 다음 매수). 체결일에 거래가 없으면 매수는 취소, 매도는 다음 거래일로 미룸 ② 손절(저가 ≤ 손절가, 시가가 이미 낮으면 시가) ③ 종가 평가 ④ 판단일이면 보유 기간 만료 매도와 신규 매수 결정.
- 판단일: 시험 첫 거래일을 0번으로 세어 `rebalanceEveryTradingDays`의 배수인 날. 보유 기간도 거래일 수(달력 위치 차이)로 셉니다.
- 매수 예산: 판단일 (현금 + 매도 예정 종목 종가 평가) − 총자산 × `minimumCashRatio`를 변동성 반비례로 나누고, 한 종목은 총자산 × `maxPositionWeight` 이하. 체결 때 예산과 현금 중 작은 값으로 `내림(금액 ÷ (체결가 × (1 + 수수료율)))`주.
- 손절가 = 슬리피지 반영 매수가 × (1 − stopLossPct/100). stopLossPct 0이면 손절 없음. 전일 대비 −29% 이하로 마감한 날의 손절은 하한가 부근 표시(`limit_down_flag`).
- RSI는 최근 P개 일간 변화의 단순 평균(Cutler 방식)입니다. 변동성은 최근 V개 일간 수익률의 표본 표준편차입니다.
- 지표: 연환산은 252거래일, 샤프는 무위험 수익률 0. 비교 기준은 같은 기간 KOSPI 첫날 종가 → 마지막 날 종가. 마지막 날 보유분은 종가(슬리피지 반영)로 정리해 거래 횟수·실현손익에 넣습니다(END_OF_TEST).
- 후보: 종목 마스터의 KOSPI·KOSDAQ 상장 보통주 중 시험 기간에 일봉이 있는 종목. 거래정지 여부는 수집일 기준이라 백테스트에는 쓰지 않고(미래 정보), PAPER는 오늘 기준으로 뺍니다. 사용자가 "제외"로 둔 종목은 PAPER 후보에서 뺍니다.
- 메모리: 3년 × 약 2,600종목 일봉을 한 번에 읽습니다(JDBC 스트리밍, 종목별 배열). 한 번에 한 실행만 허용합니다.
- 검증: `StrategyEngineTest`(미래 데이터 차단, 다음 날 시가·슬리피지·수수료·정수 주식 수, 갭 하락 손절, 보유 기간 매도, 변동성 반비례 상한, 유니버스, 수동 주문 합산·부분 매도), `StrategyConfigValidatorTest`, `PaperBacktestParityTest`(매일 상태를 저장·복원하는 PAPER 방식과 백테스트 결과 일치).

