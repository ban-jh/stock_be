# 웹 화면 설계: 진행 현황·투자 현황·매매 예약

- 상태: 설계 초안 (구현 전)
- 작성일: 2026-12-08
- 화면 설계도: [화면/screen-design.html](화면/screen-design.html) (브라우저로 열기. **모든 숫자는 화면 배치를 보여 주기 위한 예시이며 실제 데이터가 아닙니다.**)
- 구현 위치: stock_fe (Vue 3) + stock_be API

## 1. 사용자 요구 (2026-12-08)

1. 개발 **진행 상황**을 웹 화면에서 본다.
2. **모의(PAPER)든 실투자(LIVE)든** 투자 내용과 손익을 웹 화면에서 본다.
3. **매매를 원하는 날짜와 금액**을 입력해 매매를 진행할 수 있다.

## 2. 화면 목록과 메뉴

| 메뉴 | 화면 | 요구 | 데이터가 생기는 단계 |
|---|---|---|---|
| 대시보드 | D1 요약 | 2 | 모드·상태는 지금 가능, 자산·손익은 5단계(PAPER) / 10단계(LIVE) |
| 진행 현황 | D2 로드맵 체크리스트 | 1 | **지금 바로 가능** (로드맵 문서만 필요) |
| 투자 현황 | D3 보유·손익·거래 내역 | 2 | PAPER 5단계, LIVE 조회는 토스 보유 API로 일부 가능, LIVE 주문분은 10단계 |
| 매매 예약 | D4 운용 계획 + 수동 주문 예약 | 3 | 입력·저장은 6단계, PAPER 체결은 5단계, LIVE 체결은 10단계 |
| 백테스트 | D5 결과 비교 | (3-1단계) | 3-1단계 |
| 투자 전략 / 투자 종목 / 실행 이력 / 시스템 관리 | 기존 계획 유지 | – | 2·4·6단계 |

## 3. 모든 화면 공통 규칙

- **모드 표시:** 상단 바에 현재 보고 있는 모드(PAPER/LIVE)를 항상 표시합니다. LIVE 화면은 붉은 테두리와 "실투자" 표시로 구분합니다.
- **LIVE 잠금:** 10단계 전에는 LIVE 주문 입력을 화면과 서버 양쪽에서 막습니다. 화면은 LIVE 선택지를 잠긴 상태로 보여 주고, 서버는 `stock.execution.mode`가 PAPER면 LIVE 요청을 400으로 거부합니다.
- **전체 중지 버튼:** 대시보드와 매매 예약 화면에 둡니다. 누르면 예약된 실행과 주문이 모두 멈춥니다(4단계 전체 중지 스위치와 같은 것).
- **가짜 데이터 금지:** 실제 화면에서는 데이터가 없으면 빈 상태 안내를 보여 줍니다. 예시 숫자는 이 설계도에만 씁니다.
- **손익 색:** 한국 증권 관례대로 이익은 빨강, 손실은 파랑입니다. 색만으로 구분하지 않도록 항상 `+`/`−` 부호를 붙입니다.
- **시각 표기:** 모든 시각은 KST로 표시합니다. DB와 API 시각이 모두 KST이므로 그대로 표시합니다(1단계에서 결정).
- **인증:** 모든 API는 기존 `/api/**` Bearer 인증을 따릅니다. 브라우저는 토큰을 갖지 않습니다. 개발 중에는 Vite 개발 서버 프록시가 토큰을 붙입니다(2026-12-10 결정, `stock_fe/run-local.ps1`). 운영 배포 방식은 9단계에서 정합니다.

## 4. 화면별 설계

### D1. 대시보드
- 모드 전환 탭(PAPER / LIVE).
- 지표 카드: 총자산, 투입 원금, 총손익(금액·%), 오늘 손익, 같은 기간 KOSPI 대비 차이.
- 다음 예정 작업: 다음 자동 판단일, 예약된 수동 주문 수.
- 운영 상태: 토스 연결, 전체 중지 여부, 최근 실행 결과.
- 진행 현황 요약: 현재 단계와 전체 완료율(D2로 이동).

### D2. 진행 현황
- 맨 위: 전체 완료율, 현재 단계, 단계별 진행 막대(설계·개발·검증 완료 수).
- 단계를 누르면 설계·개발·검증 체크리스트가 펼쳐집니다. 완료 항목에는 날짜를 표시합니다.
- **읽기 전용.** 체크는 로드맵 문서(docs/03-roadmap.md)에서만 바꿉니다. 화면과 문서가 따로 놀지 않게 하기 위해서입니다.
- **구현 완료 (2026-12-08):** 화면 `/progress`(stock_fe `ProgressView.vue`), API `system.roadmap` 패키지. 이 API는 투자·계좌 데이터가 없어서 브라우저 토큰 처리 방식이 정해질 때까지 상태 확인 API처럼 인증 없이 엽니다(`ApiWebConfiguration.PUBLIC_PATHS`).
- 데이터: `GET /api/system/roadmap`. 백엔드가 로드맵 Markdown의 `## N단계.` 제목, `설계`/`개발`/`검증` 소제목, `- [x]`/`- [ ]` 항목과 `(YYYY-MM-DD)`를 읽어 JSON으로 돌려줍니다. 파일 경로는 설정 `stock.docs.roadmap-path`로 지정합니다.

### D3. 투자 현황·손익
- 모드 전환 탭(PAPER / LIVE)과 기간 선택(1개월·3개월·전체).
- 지표 카드: 총자산, 평가손익, 실현손익, 수수료·세금 합계.
- 자산 추이 차트: 내 자산과 KOSPI를 같은 시작점 100으로 맞춘 선 그래프(축 하나). 마우스를 올리면 날짜별 값이 보입니다.
- 보유 종목 표: 종목, 수량, 평균단가, 현재가, 평가금액, 평가손익(금액·%), 비중, 매수일, 손절가.
- 거래 내역 표: 날짜, 종목, 매수/매도, 수량, 체결가, 금액, 비용, 사유(자동 신호·보유 기간·손절·수동 주문).
- LIVE 탭은 토스 계좌 잔고를 기준으로 보여 주고, 시스템이 낸 주문과 토스 앱에서 직접 한 매매를 구분해 표시합니다.

손익 정의
- 평가손익 = (현재가 − 평균단가) × 보유 수량
- 실현손익 = 매도 금액 − 매수 원가 − 수수료 − 세금
- 총손익 % = (총자산 − 투입 원금) / 투입 원금
- 비교 기준 = 같은 기간 KOSPI 지수 변화율

### D4. 매매 예약
두 가지 입력을 한 화면에 둡니다.

**① 운용 계획 (자동 매매를 언제, 얼마로 시작할지)**

| 입력 | 규칙 |
|---|---|
| 모드 | PAPER (LIVE는 10단계 전 잠금) |
| 전략 | 활성화된 PAPER 전략 버전 중 선택 |
| 시작일 | 오늘 이후의 거래일. 휴장일이면 거부 |
| 투자금 | 원 단위. 최소·최대 한도는 설정값 |
| 종료일 | 선택. 비우면 중지할 때까지 |
| 손실 한도 | 선택. 투입금 대비 누적 손실이 −X%에 닿으면 자동 중지 |

모드마다 동시에 진행되는 계획은 하나입니다. 계획이 시작되면 전략이 2~3거래일마다 자동으로 판단·매매합니다.

**② 수동 주문 예약 (특정 날짜에 특정 종목을 얼마만큼)**

| 입력 | 규칙 |
|---|---|
| 모드 | PAPER (LIVE 잠금) |
| 날짜 | 오늘 이후의 거래일 |
| 종목 | 종목 목록에서 검색해 선택 |
| 매수/매도 | 매수는 금액 입력, 매도는 수량 또는 전량 |
| 금액 | 매수 금액(원). 수량 = 내림(금액 ÷ 체결가). 0주면 실패로 기록 |
| 가격 방식 | 처음에는 "그날 시가"만 지원 |

- 제출 전 확인 창에서 모드, 날짜, 종목, 금액, 예상 수량을 다시 보여 줍니다.
- 상태: `SCHEDULED`(예약) → `EXECUTED`(체결) / `FAILED`(실패, 사유 표시) / `CANCELLED`(취소). 예약일 전까지 취소할 수 있습니다.
- 같은 요청이 두 번 저장되지 않도록 화면이 멱등 키를 함께 보냅니다.
- 수동 주문도 4단계 위험 검사(전체 중지, 휴장일, 투자 한도)를 똑같이 거칩니다.

### D5. 백테스트 결과
- 실행 목록: 전략·버전, 기간(검증 구간 여부), 총수익률, KOSPI 대비, 최대 낙폭, 거래 횟수.
- 상세: 자산 곡선 vs KOSPI, 지표 표, 비용 민감도(0/기본/2배), 데이터 한계(생존 편향 종목 수).

## 5. 필요한 API (계획)

| Method | 경로 | 화면 | 단계 |
|---|---|---|---|
| GET | `/api/system/roadmap` | D2 | 7 (앞당겨 구현 가능) |
| GET | `/api/portfolio/summary?mode=` | D1·D3 | 5 / 10 |
| GET | `/api/portfolio/holdings?mode=` | D3 | 5 / 10 |
| GET | `/api/portfolio/equity?mode=&from=&to=` | D3 | 5 / 10 |
| GET | `/api/portfolio/trades?mode=&from=&to=` | D3 | 5 / 10 |
| GET·POST | `/api/investment-plans` | D4 | 6 |
| POST | `/api/investment-plans/{id}/stop` | D4 | 6 |
| GET·POST | `/api/order-requests` | D4 | 6 |
| POST | `/api/order-requests/{id}/cancel` | D4 | 6 |
| POST | `/api/system/kill-switch` | D1·D4 | 4 |
| GET | `/api/backtests`, `/api/backtests/{id}` | D5 | 3-1 |

## 6. 필요한 테이블 (계획, DDL 미작성)

- `aim_investment_plan`: 계획 ID, 모드, 전략 코드·버전, 시작일, 종료일, 투자금, 손실 한도, 상태(SCHEDULED/ACTIVE/STOPPED/ENDED), 중지 사유.
- `aim_order_request`: 요청 ID, 멱등 키, 모드, 예약일, 종목, 매수/매도, 금액 또는 수량, 가격 방식, 상태, 실패 사유, 연결된 `aim_order` ID.
- 포트폴리오 스냅샷(현금·보유·평균단가)과 체결 테이블은 5단계 설계에서 정합니다.

## 7. 미정 사항

- 투자금 최소·최대 한도 값 → 시스템 관리 화면 설정(사용자가 정함, 05-user-decisions.md A3·A4)
- 수동 주문에 지정가를 허용할지 → 지금은 시가만(C3)
- 운용 계획 진행 중 수동 주문을 허용할지 → 진행 계획의 계좌에서만 허용, 같은 종목은 수량 합산(C2)
- LIVE 탭에서 토스 앱으로 직접 한 매매를 손익 계산에 포함하는 방식

## 8. 구현 현황 (2026-12-10, 2026-12-15 서버 연결)

| 메뉴 | 경로 | 상태 | 사용 API |
|---|---|---|---|
| 대시보드 | `/dashboard` | 구현 | `/api/system/health`, `/api/system/status`, `/api/strategies`, `/api/executions`, `/api/market-data/summary`, `/api/system/roadmap`, 계획 API(`/api/portfolio/summary`, `/api/investment-plans`, `/api/order-requests`) |
| 진행 현황 | `/progress` | 구현 | `/api/system/roadmap` |
| 투자 현황 | `/portfolio` | 구현(PAPER, 2026-12-15) · LIVE는 토스 직접 조회만 | 계획 API `/api/portfolio/*?mode=`, 토스 직접 조회 `/api/toss/accounts`, `/api/toss/accounts/{seq}/holdings` |
| 매매 예약 | `/orders` | 구현(PAPER, 2026-12-15) | 계획 API `/api/investment-plans`, `/api/order-requests` |
| 투자 전략 | `/strategies` | 구현 | `/api/strategies` |
| 투자 종목 | `/instruments` | 구현 | `/api/instruments` |
| 백테스트 | `/backtests` | 구현(2026-12-15) | 계획 API `/api/backtests` |
| 실행 이력 | `/executions` | 구현(조회 + PAPER 지금 실행, 2026-12-15) | `/api/executions` |
| 시장 데이터 | `/market-data` | 구현 | `/api/market-data/*` |
| 시스템 관리 | `/system` | 구현(+ 설정·전체 중지·휴장일, 2026-12-15) | `/api/system/status`, `/api/ai-usage`, `/api/system/settings`, `/api/system/kill-switch`, `/api/system/holidays` |

**서버 기능이 없을 때:** 계획된 API 경로가 없으면 백엔드가 404 `NOT_FOUND`를 주고, 화면(`isNotReady()`)은 "서버 기능 준비 전" 안내를 보여 주며 저장·실행 버튼을 잠급니다. 숫자는 표시하지 않습니다. 백엔드가 아래 계약대로 API를 만들면 화면 수정 없이 동작합니다.

**화면이 기대하는 응답 계약 (stock_fe `src/api/index.ts`, 백엔드 구현 시 이 형식을 기준으로 하고 바꾸면 양쪽을 함께 고침).** 금액은 원, 비율은 소수(0.123 = 12.3%), 날짜는 `YYYY-MM-DD`, 시각은 KST.

- `PortfolioSummary`: mode, asOf, totalAssets, investedPrincipal, cashBalance, evaluationProfit, realizedProfit, totalProfit, totalProfitRate, todayProfit, feesAndTaxes, benchmarkReturnRate
- `Holding`: symbol, displayName, quantity, averagePrice, currentPrice, marketValue, evaluationProfit, evaluationProfitRate, weight, boughtOn, stopPrice, source(`SYSTEM`/`EXTERNAL`)
- `EquityPoint`: tradeDate, equity, benchmark(KOSPI 종가). 화면이 시작점 100으로 맞춰 한 축에 그림
- `Trade`: tradeDate, symbol, displayName, side(`BUY`/`SELL`), quantity, price, amount, cost, reason(`SIGNAL`/`HOLDING_PERIOD`/`STOP_LOSS`/`MANUAL`), source
- `InvestmentPlan`: planId, mode, strategyCode, strategyVersion, startDate, endDate, investmentAmount, lossLimitRate, status(`SCHEDULED`/`ACTIVE`/`STOPPED`/`ENDED`), stopReason, createdAt. 생성 요청에 idempotencyKey 포함
- `OrderRequest`: requestId, idempotencyKey, mode, scheduledDate, marketCode, symbol, displayName, side, amount, quantity, sellAll, priceType(`OPEN`), status(`SCHEDULED`/`EXECUTED`/`FAILED`/`CANCELLED`), failureReason, createdAt. 생성 요청은 instrumentId로 종목 지정
- `BacktestRun`: runId(문자열 UUID, 2026-12-15 숫자에서 변경), strategyCode, strategyVersion, startDate, endDate, segment(`FULL`/`TRAIN`/`TEST`), costMode(`ZERO`/`BASE`/`DOUBLE`), status, metrics(totalReturn, annualReturn, maxDrawdown, volatility, sharpe, winRate, averageProfit, tradeCount, turnover, totalCost), benchmarkReturn, survivorshipNote, message, createdAt, finishedAt
- `BacktestDetail` = BacktestRun + equity(EquityPoint[]), trades(Trade[]), sensitivity({costMode, totalReturn, maxDrawdown, tradeCount}[]), config, dataNotes
- 2026-12-15 추가 필드: `PortfolioSummary`에 planId·planStatus·strategyCode·strategyVersion, `Holding.priceDate`, `Trade`에 realizedProfit·rationale·limitDownFlag, reason에 `END_OF_TEST`, `BacktestRun.initialCash`. PAPER 계획이 없으면 포트폴리오 API는 409(화면은 "운용 계획을 먼저 만드세요")

자산 곡선 차트는 dataviz 기본 팔레트 1번(파랑 `#257de0`, 내 자산·전략)과 2번(주황 `#f47230`, KOSPI, 점선)을 쓰며 팔레트 검증기를 통과했습니다. 이중 축은 쓰지 않고, 범례·마우스 오버 툴팁·표로 보기를 제공합니다.
