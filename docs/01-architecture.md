# 백엔드 설계

## 1. 목적과 경계

애플리케이션은 본인 계좌 관리용 단일 Spring Boot 서비스입니다. 외부 데이터 제공자는 토스증권 Open API이며, 저장소는 MariaDB입니다. 프론트엔드는 별도 Vue 앱으로 실행하고 JSON REST API를 호출합니다.

현재는 초기 골격만 구현되어 있습니다. 상태 확인과 연결 상태 요약 외에는 투자 도메인 기능이 준비되지 않았습니다. 문서에서 계획 기능과 구현 완료 기능을 혼동하지 않습니다.

## 2. 기술 구성

- Java 17 / Spring Boot 4.0.0
- Spring MVC, Validation, JDBC
- Spring Boot Jackson JSON starter (Jackson 3 데이터 바인딩)
- MyBatis 4.0.1 및 XML Mapper
- MariaDB JDBC Driver
- 애플리케이션 포트 38081
- 기본 실행 모드 PAPER, 주문 실행 비활성

HolyLife의 단일 애플리케이션 및 계층형 패키지 배치 방식을 참고합니다. HolyLife가 사용하는 MariaDB, MyBatis XML, application 프로파일 분리도 적용합니다.

## 3. 현재 패키지 지도

기본 패키지는 org.shaloman.pj입니다(2026-12-15 기준).

- StockApplication: 애플리케이션 시작 및 스케줄 기능 기반(`@EnableScheduling`)
- common.api / common.exception: ApiResponse 공통 응답, 전역 예외 처리
- system: 상태(`status`), 로드맵(`roadmap`), 설정·전체 중지·휴장일(`setting`)
- dashboard.controller: 미연결 상태 요약
- investment.strategy / instrument / execution: 전략 버전(설정 schemaVersion 1 검증, 활성 버전 하나), 투자 종목, 실행 이력
- investment.portfolio.dto: 화면 계약 공용 모델(EquityPointView, TradeView)
- market.toss: 토스 API 인증·시세·계좌·종목·캔들 조회 어댑터
- marketdata: 종목 마스터·일봉 수집, 엔진 입력 로더(`EngineDataLoader`)
- engine: 백테스트·PAPER 공용 판단·체결 엔진(DB·Spring 의존 없음)
- backtest: 백테스트 실행(비동기)·결과 저장·조회
- risk: 실행 전 검사(`ExecutionGuard`), 거래일 달력(`MarketCalendar`)
- trading: 운용 계획, 수동 주문 예약, PAPER 실행 유스케이스, 포트폴리오 조회, 매일 일정, 재시작 복구
- ai: AI 사용량 기록(공급자 호출은 8단계)
- config: API 인증 인터셉터
- resources/mapper: MyBatis XML(도메인별 폴더)

향후 도메인 구현은 controller/service/dto/mapper/domain 하위 계층으로 구성합니다. 빈 패키지 설명 파일은 모듈 경계만 선언하며 실제 기능 구현을 의미하지 않습니다.

## 4. 현재 API

### GET /api/system/health

서버 응답 여부, PAPER 모드, 브로커·AI 미연결 여부, 확인 시각을 반환합니다. status=UP은 웹 프로세스가 응답한다는 뜻이며 DB 또는 외부 서비스의 상태를 보증하지 않습니다.

### GET /api/system/status

시스템 관리 화면용 실제 상태입니다(인증 필요). 실행 모드·자동 실행 여부, 토스 연동 설정과 키 설정 여부(연결 성공 여부는 아님), 토스 호출 간격, AI 월간 한도와 이번 달 호출 수, DB 연결 여부·세션 시간대·DB 시각, 서버 시각(KST), 과거 일봉 수집 기간을 반환합니다. 비밀값은 담지 않으며 DB 조회가 실패하면 `databaseReachable=false`로 응답합니다(`system.status`).

### 설정·전체 중지·휴장일 (2026-12-15, `system.setting`)

- `GET /api/system/settings` → 화면에서 바꿀 수 있는 설정과 전체 중지 상태(`execution.enabled`, `schedule.enabled`, `risk.plan_min_amount`, `risk.plan_max_amount`, `risk.order_max_amount`, `execution.kill_switch`, `execution.kill_switch_reason`). 값은 문자열, 비어 있으면 미설정
- `PUT /api/system/settings/{key}` `{"value":"..."}` → 위 5개 키만 허용. `*.enabled`는 true/false, 금액은 0보다 큰 원 단위 숫자 또는 빈 값. 최소 > 최대면 400. 실행 모드(PAPER)는 바꿀 수 없음
- `POST /api/system/kill-switch` `{"active":true,"reason":"..."}` → 전체 중지 켜기/끄기
- `GET /api/system/holidays?year=`, `POST /api/system/holidays` `{"holidayDate","description"}`, `DELETE /api/system/holidays/{date}` → 평일 휴장일(`aim_market_holiday`)

`GET /api/system/status`의 `executionEnabled`는 DB 설정 `execution.enabled` 값이며 `killSwitchActive`가 추가되었습니다.

### GET /api/dashboard/summary

현재 실행 모드와 브로커/시세/AI/포트폴리오 연결 상태를 반환합니다. 토스 연동 전 상태는 NOT_CONNECTED, DISABLED, NOT_AVAILABLE입니다. 자산 잔고와 수익률은 반환하지 않습니다.

응답은 success, data, error 필드를 갖는 ApiResponse로 감쌉니다.

## 5. 목표 모듈 및 책임

### market.toss

OAuth 토큰과 허용 IP 등 인증·연결 설정을 서버에서 관리합니다. 가격, 호가, 체결, 캔들, 계좌 잔고 응답을 내부 심볼·시장·통화 모델로 변환합니다. 요청 한도, 429, 지연/오래된 데이터, 외부 장애를 명시적으로 처리합니다. 토큰과 계좌정보를 로그에 기록하지 않습니다.

### investment.instrument

KR/US 시장, 주식/ETF 유형, 토스 심볼, 표시명, 관심·허용·제외 상태를 저장합니다. 허용 종목만 전략 평가 대상으로 전달합니다.

### investment.strategy

설정 변경은 기존 버전을 덮어쓰지 않고 새 버전으로 저장합니다. 각 실행과 보유 포지션에는 판단 당시 전략 버전을 연결합니다. 전략 파라미터는 DTO 입력 검증과 서버 측 범위 검증을 거칩니다.

### investment.portfolio

토스 잔고와 내부 실행 기록을 구분합니다. 현금, 보유 수량, 평균 매입가, 현재가, 통화, 환율 기준 시각을 추적합니다. 수익률 계산은 수수료·세금과 환율 반영 여부를 명시합니다.

### investment.execution

자동 예약과 수동 요청을 같은 유스케이스로 연결하되 실행 원인을 기록합니다. PAPER 주문/체결과 나중에 추가될 실계좌 주문 어댑터를 분리합니다. 멱등 키와 실행 잠금으로 스케줄 중복이나 버튼 중복 제출에 의한 중복 주문을 막습니다.

### ai

호출 전에 잔여 월간 한도와 비용 한도를 검증합니다. 초과 시 AI 분석 및 신규 투자 실행을 중단하고 사유를 남깁니다. AI의 제안은 사용자 승인과 백테스트/위험 제한을 거치기 전까지 활성 전략을 변경하지 않습니다.

## 6. 목표 실행 순서

예약 실행 또는 수동 실행 → 전체 중지 검사 → AI 한도 검사 → 시장 시간 및 시세 신선도 검사 → 활성 전략 버전과 허용 종목 조회 → 정량 판단과 AI 보조 분석 → 투자 한도 및 중복 주문 검사 → PAPER 주문 기록 → 실행 결과와 근거 저장.

AI 한도 초과, API 오류, 시세 오래됨, 시장 휴장, 위험 한도 위반은 신규 매매를 중단시키는 조건입니다. 실패 사유는 화면과 실행 이력에서 확인할 수 있게 저장합니다.

## 7. 데이터 및 설정 원칙

MariaDB 연결은 application.yml의 공통값과 local/dev/prod 프로파일을 사용합니다. 현재 기본 로컬값은 localhost:3306/stock, 사용자 stock입니다. 실제 비밀번호는 운영 환경에서 외부 설정으로 전달해야 합니다.

Mapper XML은 classpath:mapper/**/*.xml에서 탐색하며 underscore 컬럼명을 camelCase 필드로 자동 매핑합니다. SQL은 바인딩 파라미터를 사용하고 문자열 연결로 사용자 입력을 쿼리에 삽입하지 않습니다.

토스 API 키, AI 키, 계좌 식별 민감정보는 Git 추적 파일·프론트엔드 번들·일반 로그에 두지 않습니다. 개인 전용 시스템이어도 관리 화면 접근과 서버 포트 노출을 최소화합니다.

## 8. 운영상 미구현 항목

- 스키마 마이그레이션 도구(지금은 dbscript를 직접 적용)
- 운영 환경 시크릿 주입·고정 공인 IP·운영 서버(9단계)
- AI 공급자 호출(8단계, 한도 검사 `ExecutionGuard.requireAiCallAllowed()`는 준비됨)
- 알림(9단계)
- 실계좌 주문은 PAPER 운영 검증 이후 별도 설계(10단계). 코드 없음

## 3-1단계 백테스트 (2026-12-15 엔진·API 구현)
과거 데이터 수집은 구현되어 있습니다(`marketdata` 패키지). 토스 어댑터는 `market.toss.service.TossStockInfoService`(`/stocks/all`, `/stocks`)와 `TossChartService`(`/candles`, `/market-indicators/{KOSPI|KOSDAQ}/candles`)이며, 내부 모델 `TossListedStock`·`TossStockDetail`·`TossDailyCandle`·`TossCandlePage`로만 밖에 내보냅니다. 수집은 백그라운드 스레드 하나에서 종목 마스터 → 지수 일봉 → 종목 일봉 순서로 돌고, 동시에 하나만 실행됩니다. 일봉 수집 대상은 KOSPI·KOSDAQ 상장(ACTIVE) 보통주이며 기간은 `stock.market-data.history-years`(기본 3년)입니다. 이미 받은 종목은 마지막 저장일 이후만 받고, 겹치는 날 종가가 다르면(수정주가 재계산) 그 종목 전체를 다시 받습니다. 오늘 일봉은 KST 20:30 이후에만 확정값으로 저장합니다. 토스 429·401·403·미설정이면 즉시 멈추고, 다시 실행하면 이어서 받습니다. 작업 상태는 서버 메모리에만 있어 재시작하면 사라집니다.

- `POST /api/market-data/collections` `{"targets":["STOCKS","INDICES","CANDLES"]}` → 202, 작업 상태. 실행 중이면 409 `CONFLICT`
- `GET /api/market-data/collections/latest` → 최근 작업 상태(진행 종목 수, 저장 행 수, 404·실패·재수집 종목 수, 메시지)
- `POST /api/market-data/collections/stop` → 지금 종목까지 저장하고 중지. 실행 중이 아니면 409
- `GET /api/market-data/summary` → 시장·상태별 종목 수, 일봉 보유 범위(종목/지수)
- 개발용: `MARKET_DATA_COLLECT_ON_START=STOCKS,INDICES,CANDLES`이면 기동 직후 수집을 시작합니다(기본 꺼짐).

엔진은 `engine` 패키지이며 docs/설계/04-backtest.md를 기준으로 합니다. `MarketDataView`(기준일까지의 데이터만 노출), `UniverseSelector`, `EntrySignal`, 손절·보유 기간·최고가 대비 하락 매도(`StrategyEngine` 안의 ExitRule), `PositionSizer`, `FillModel`, `CostModel`, `EngineState`(현금·보유·대기 주문, 설계의 Portfolio)로 나누고, 하루 처리 `StrategyEngine.processDay`를 백테스트(`BacktestRunner`)와 5단계 PAPER(`trading.service.PaperRunService`)가 함께 씁니다. 전략 설정은 `StrategyConfigValidator`가 schemaVersion 1 규칙으로 검사합니다. 테이블은 dbscript/02_schema_market_data.sql(aim_stock_master, aim_daily_candle, aim_backtest_run/trade/equity)과 03_schema_trading.sql(cost_mode, realized_pnl 추가)에 있습니다.

- `POST /api/backtests` `{strategyCode, strategyVersion, startDate, endDate, segment: FULL|TRAIN|TEST, costMode: ZERO|BASE|DOUBLE, initialCash?}` → 202, 실행 요약(status RUNNING). 한 번에 하나만 실행(실행 중이면 409). TRAIN은 기간 거래일의 앞 70%, TEST는 뒤 30%. initialCash 기본 1,000만 원(가상). 같은 데이터로 비용 0·기본·2배를 함께 돌려 민감도를 저장하고, 요청한 비용 설정의 거래·일별 자산만 상세로 저장
- `GET /api/backtests` → 최근 100건 요약(status RUNNING/SUCCEEDED/FAILED, metrics: totalReturn, annualReturn, maxDrawdown, volatility, sharpe, winRate, averageProfit, tradeCount, turnover, totalCost 등, benchmarkReturn=KOSPI)
- `GET /api/backtests/{runId}` → 요약 + equity, trades, sensitivity, config(실행 당시 설정 사본), dataNotes(생존 편향 메모, 후보·데이터 종목 수, 사용한 비용)
- 거래일 달력과 비교 기준은 KOSPI 지수 일봉. 판단은 t일 종가, 체결은 t+1일 시가, 손절은 저가 기준 손절가(갭 하락이면 시가), 최고가 대비 하락 매도는 거래 사유 TRAILING_STOP, 마지막 날 보유분은 종가로 정리(END_OF_TEST). 거래량 0인 날은 거래 없음으로 봄. 시장 추세 조건은 같은 KOSPI 일봉을 `MarketDataView`에 따로 넣어 계산. 서버 재시작 시 RUNNING 실행은 FAILED로 정리

## 4·5·6단계 PAPER 가상매매 (2026-12-15, `risk`, `trading`)

실행 순서(00-development-workflow.md 5절): `ExecutionGuard.check()`(PAPER 모드, 실행 사용 설정, 전체 중지, AI 월간 한도) → 진행 중 계획 → 장 마감·시세 신선도(일봉 확정 KST 20:30, `MarketCalendar`, 최신 KOSPI 일봉 날짜) → 전략 버전 설정 검증·제외 종목·투자금·최소 현금 → 멱등 키(`aim_execution.idempotency_key`)와 프로세스 잠금 → 날짜별 판단 근거·체결·상태 저장(하루 한 트랜잭션). 실계좌 주문 경로는 없습니다.

- `GET·POST /api/investment-plans`, `POST /api/investment-plans/{id}/stop`: 운용 계획. PAPER만, 모드당 진행 계획 1개(`active_slot` UNIQUE), 시작일은 오늘 이후 거래일, 투자금은 설정 한도 안(한도 미설정이면 400), 손실 한도(소수) 선택. 만들면 가상 계좌(`aim_paper_state`, 현금 = 투자금)가 생김
- `GET·POST /api/order-requests`, `POST /api/order-requests/{id}/cancel`: 수동 주문 예약. PAPER만, 진행 중 계획 필요, 오늘 이후 거래일, 매수는 금액(설정 1건 최대 이하), 매도는 수량 또는 전량, 그날 시가. 예약일 전까지만 취소. 예약일에 거래가 없거나 0주면 FAILED와 사유
- `POST /api/executions/paper-run` `{"idempotencyKey"}`: PAPER 수동 실행. 매일 일정과 같은 유스케이스, 같은 키면 처음 결과 반환, 실행 중이면 409. 결과는 `aim_execution`(status COMPLETED/STOPPED/FAILED, stop_reason, summary_json에 날짜별 판단 근거)
- `GET /api/portfolio/summary|holdings|equity|trades?mode=PAPER[&from&to]`: 진행 중이거나 가장 최근 PAPER 계획의 가상 계좌. 계획이 없으면 409, `mode=LIVE`는 404(10단계)
- 매일 일정(`DailyScheduler`, 설정 `schedule.enabled=true`일 때): 평일 20:40 지수·일봉 증분 수집, 21:00~23:45 15분마다 그날 일봉이 저장됐으면 PAPER 실행(키 `SCHEDULED-PAPER-<거래일>`), 수집 실패 시 전체 중지 자동 켬
- 재시작 복구(`StartupRecovery`): RUNNING으로 남은 실행·백테스트를 FAILED로 정리

## 웹 화면 (2026-12-15 모든 메뉴 구현)
화면 구성, 화면별 API, LIVE 주문 잠금, 손익 정의는 docs/설계/05-web-screens.md를 기준으로 합니다. 진행 현황 화면(구현됨)은 `GET /api/system/roadmap`(`system.roadmap`, 인증 없이 공개, 요청마다 문서를 다시 읽음, 경로 설정 `stock.docs.roadmap-path` 기본값 `docs/03-roadmap.md`)이 docs/03-roadmap.md의 체크리스트를 읽어 반환하므로, 로드맵 문서가 진행 상황의 유일한 원본입니다. 운용 계획(`aim_investment_plan`)과 수동 주문 예약(`aim_order_request`)은 2026-12-15 추가했습니다.

## 데이터베이스 상세 설계
핵심 테이블 컬럼·제약·인덱스와 ERD는 docs/설계/01-database-schema.md를 기준으로 합니다. DDL은 2026-12-08 Docker 개발용 MariaDB 11.4에 적용해 확인했습니다.

## 2단계 도메인 API 구현
전략 버전, 투자 종목, 실행 이력, AI 사용량의 API와 MyBatis 접근 초안이 구현되었습니다. 경로·요청/응답·오류 정책·구현 경계는 docs/설계/02-domain-api.md를 기준으로 합니다. 2026-12-15부터 전략 버전 저장 시 설정을 schemaVersion 1 규칙으로 검사하고(틀리면 400), 같은 전략 코드의 활성 버전은 DB 제약(`uk_strategy_enabled`)과 행 잠금으로 하나만 남깁니다.

## 3단계 토스 읽기 전용 조회 API

- `GET /api/toss/prices?symbols=005930,AAPL`
- `GET /api/toss/accounts`
- `GET /api/toss/accounts/{accountSeq}/holdings`

이 경로를 포함해 `/api/system/health`, `/api/dashboard/summary`, `/api/system/roadmap`을 제외한 모든 `/api/**` 경로는 `Authorization: Bearer <STOCK_API_ACCESS_TOKEN>` 개인 인증을 요구합니다(`config.ApiWebConfiguration`). 토스 연동이 꺼져 있거나 키가 없으면 503 `TOSS_NOT_CONFIGURED`를 반환합니다. 토큰이 비어 있으면 503, 불일치하면 401이며, 계좌 관련 응답은 인증 통과 후에만 반환됩니다. 토스 호출은 프로세스 내 기본 500ms 간격을 지키며, 토스가 429를 반환하면 재호출하지 않고 429와 `Retry-After`를 전달합니다. API 응답은 공통 `ApiResponse`로 감쌉니다.

현재가 응답은 `TossPriceQuote(symbol, timestamp, lastPrice, currency)`로, 계좌 목록은 `TossAccountSummary(accountSeq, accountType, maskedAccountNo)`로 변환합니다. 계좌번호 원문은 반환하지 않습니다. 보유 종목은 연결 계좌에 현재 항목이 없어 공급자 응답 구조를 보존하고, 실제 보유 행이 생기면 필드 계약을 확인해 타입을 추가합니다. 시장 전체 시세는 DB에 저장하지 않고 PAPER 실행에서 사용한 선택 시세만 실행 근거로 남깁니다.
