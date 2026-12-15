# 개발 절차

## 1. 프로젝트 목표와 범위

Stock Backend는 본인 토스증권 계좌를 사용하는 개인 전용 AIM 서버입니다. 국내·미국 주식 및 ETF를 다룹니다. 예약 실행을 기본으로 하되 수동 실행도 지원할 계획입니다. AI 월간 한도에 도달하면 AI 분석 및 신규 투자 실행을 멈춥니다.

현재 코드는 시작 골격입니다. 토스 API, AI, 데이터베이스 테이블, 예약 매매, PAPER 주문 시뮬레이터는 아직 구현되어 있지 않습니다. 서버 상태 및 대시보드 연결 상태 API만 존재합니다. 실제 투자 데이터나 주문 결과를 임의 값으로 대체하지 않습니다.

## 2. 기술과 로컬 환경

- Java 17, Spring Boot 4, Maven
- MariaDB, JDBC, MyBatis XML Mapper
- 기본 백엔드 포트: 38081
- 프론트 개발 서버: 38080, /api 경로를 백엔드로 프록시. 보호된 API를 쓰는 화면은 `stock_fe
un-local.ps1`로 실행해야 합니다. 이 스크립트가 백엔드 `.env.properties`의 `STOCK_API_ACCESS_TOKEN`(DPAPI)을 풀어 Vite 프로세스 환경변수로만 넘기고, 프록시가 요청마다 `Authorization` 헤더를 붙입니다. 브라우저와 번들에는 토큰이 없고, 개발 서버는 localhost에서만 엽니다. `npm run dev`로만 실행하면 보호된 화면은 401/503 안내가 나옵니다.
- 기본 실행 모드: PAPER
- 실주문 기본값: 비활성

MariaDB에 stock 데이터베이스와 개발 계정을 준비합니다. 현재 application.yml의 접속 기본값은 localhost:3306, 데이터베이스 stock, 사용자 stock, 빈 비밀번호입니다. 개발 PC의 실제 환경에 맞게 수정하거나 배포 전 환경별 설정을 외부 비밀 저장소로 옮깁니다. 비밀번호·토스 API 키·AI 키는 저장소에 커밋하지 않습니다.

### 개발용 MariaDB (Docker)

Docker Desktop을 켠 뒤 stock_be 디렉터리에서 `docker compose -f docker-compose.dev.yml up -d --wait`를 실행합니다. MariaDB 11.4 컨테이너가 127.0.0.1:3306에만 열리며, 볼륨이 비어 있는 처음 한 번만 `dbscript/*.sql`이 자동 적용됩니다. 개발 계정 비밀번호는 로컬 테스트 값 `stock_dev`이므로 `.env.properties`에 `DB_PASSWORD=stock_dev`를 추가하거나 실행 전에 `DB_PASSWORD` 환경변수를 설정합니다. 스키마를 처음부터 다시 적용하려면 `docker compose -f docker-compose.dev.yml down -v`로 볼륨까지 지운 뒤 다시 올립니다(개발 데이터가 모두 삭제됩니다).

로컬 실행은 stock_be 디렉터리에서 Maven Spring Boot 실행 명령을 사용합니다. 애플리케이션 상태는 GET /api/system/health로 확인합니다. API 응답은 공통 ApiResponse 형식입니다.

`/api/system/health`, `/api/dashboard/summary`, `/api/system/roadmap`을 제외한 모든 `/api/**` 경로는 `Authorization: Bearer <STOCK_API_ACCESS_TOKEN>`이 필요합니다. 토큰을 설정하지 않으면 보호 경로는 503으로 막힙니다.

진행 현황 API는 `docs/03-roadmap.md`를 상대 경로로 읽으므로 서버는 stock_be 디렉터리에서 실행합니다. 다른 위치에서 실행하면 `STOCK_DOCS_ROADMAP_PATH`로 경로를 지정합니다.

### 백테스트용 과거 데이터 수집

토스 키가 필요하므로 `run-local.ps1`로 실행합니다. `.env.properties`의 `TOSS_API_ENABLED`가 false이면 실행할 때 환경변수로 켭니다. 토큰 없이 로컬에서 수집하려면 `MARKET_DATA_COLLECT_ON_START`를 함께 넘깁니다.

```powershell
$env:DB_PASSWORD='stock_dev'; $env:TOSS_API_ENABLED='true'; $env:MARKET_DATA_COLLECT_ON_START='STOCKS,INDICES,CANDLES'; .\run-local.ps1
```

최초 수집은 0.5초 간격으로 약 1~1.5시간 걸립니다. 진행은 서버 로그의 `일봉 수집 진행 N/M` 줄이나 `GET /api/market-data/collections/latest`로 봅니다. 중간에 멈춰도 다시 실행하면 이어서 받습니다.

### DB 스크립트 추가 적용 (2026-12-15)

3-1·4·5·6단계 테이블은 `dbscript/03_schema_trading.sql`에 있습니다. 새로 만든 개발 DB에는 자동 적용되고, 이미 있는 개발 DB에는 한 번 직접 적용합니다(여러 번 실행해도 안전). 최고가 대비 하락 매도용 열은 `dbscript/04_schema_trailing_stop.sql`이며 같은 방법으로 03 다음에 적용합니다. 적용하지 않고 새 코드를 실행하면 PAPER 보유 저장이 실패합니다. 발행주식수 열은 `dbscript/05_schema_shares_outstanding.sql`이며, 적용하지 않으면 종목 마스터 수집이 실패합니다.

```powershell
Get-Content dbscript\03_schema_trading.sql -Raw | docker exec -i stock-mariadb-dev mariadb -ustock -pstock_dev stock
Get-Content dbscript\04_schema_trailing_stop.sql -Raw | docker exec -i stock-mariadb-dev mariadb -ustock -pstock_dev stock
Get-Content dbscript\05_schema_shares_outstanding.sql -Raw | docker exec -i stock-mariadb-dev mariadb -ustock -pstock_dev stock
```

### PAPER 가상매매 실행 준비 (2026-12-15)

1. 투자 전략 화면에서 schemaVersion 1 설정으로 전략 버전을 만들고 활성화합니다(수수료·세율·파라미터는 사용자가 정함, docs/05-user-decisions.md).
2. 시스템 관리 화면에서 투자금 최소·최대, 수동 매수 1건 최대, 평일 휴장일을 정하고 "PAPER 실행 사용"을 켭니다.
3. 매매 예약 화면에서 PAPER 운용 계획을 만듭니다.
4. 매일 일정을 쓰려면 시스템 관리에서 "매일 자동 일정"을 켭니다. 평일 20:40에 토스로 일봉을 받으므로 토스 연동(`TOSS_API_ENABLED=true`)과 허용 IP가 필요합니다. 쓰지 않으면 일봉을 수집한 뒤 실행 이력 화면의 "PAPER 지금 실행"을 누릅니다.

실행 사용 여부는 DB 설정 `execution.enabled`로만 정합니다(application.yml의 `stock.execution.enabled`는 2026-12-15 제거). 실행 모드 `stock.execution.mode`는 PAPER만 허용됩니다.

### 문자 인코딩과 시간대

모든 계층을 UTF-8로 맞춥니다. 한글 Windows의 Java 17은 기본 인코딩이 MS949이므로 `pom.xml`에서 컴파일·실행(`spring-boot:run`)·테스트 모두 `-Dfile.encoding=UTF-8`로 고정하고, `application.yml`에서 요청·응답과 로그 문자셋을 UTF-8로 지정합니다. DB는 서버·데이터베이스·테이블·연결 모두 `utf8mb4`이며, 개발 DB는 접속 도구가 다른 문자셋을 요청해도 서버 설정을 쓰도록 `--skip-character-set-client-handshake`로 띄웁니다. 텍스트 파일은 `.editorconfig`에 따라 UTF-8로 저장하되, `.ps1`은 Windows PowerShell 5.1이 한글을 바르게 읽도록 BOM이 있는 UTF-8로 저장합니다. 시각은 모두 한국 시간(KST) 기준입니다.

단위 테스트는 `mvn -q test`로 실행하며 DB 없이 돌아갑니다. Mapper SQL은 아직 자동 테스트가 없고 개발용 MariaDB에 서버를 붙여 API 호출로 확인합니다.

## 3. 권장 구현 순서

1. 환경 설정과 DB 연결을 확정하고 초기 스키마·마이그레이션 방식을 정합니다.
2. 도메인 모델과 Mapper, 서비스, DTO, 컨트롤러 순서로 읽기·쓰기 기능을 구현합니다.
3. 종목 관심/허용/제외 목록과 전략 버전 및 위험 한도를 구현합니다.
4. 토스 시세·계좌 조회를 market/toss 어댑터로 구현하고 토스 응답을 내부 모델로 변환합니다.
5. PAPER 실행 엔진, 예약 및 수동 트리거, 중복 실행 방지, 실행 이력을 구현합니다.
6. AI 분석과 비용/호출 한도를 연결합니다. 한도 확인은 분석과 신규 주문 흐름보다 먼저 수행합니다.
7. PAPER 운영으로 데이터 신선도, 시장 시간, 실패 복구, 주문 중복 방지를 확인합니다.
8. 별도 검토 후에만 실계좌 주문 기능을 구현하고 기본 비활성 상태를 유지합니다.

각 단계는 작은 기능 단위로 완료하고 API 계약, DB 스키마, 화면 연동 지점을 함께 갱신합니다.

## 4. 코드 배치 규칙

도메인별 기능은 controller, service, dto, mapper, domain 패키지로 나눕니다. 컨트롤러는 HTTP 요청과 응답 변환을 담당하며 투자 판단, DB 로직, 외부 API 세부사항을 직접 포함하지 않습니다.

- controller: 요청 경로, 검증된 입력 전달, 응답 형식 지정
- service: 업무 규칙, 트랜잭션 경계, 유스케이스 오케스트레이션
- dto: API 입력·출력 전용 객체
- mapper: MyBatis 인터페이스 및 SQL 호출
- domain: 저장·업무 모델
- resources/mapper: SQL Mapper XML
- config: 인프라와 프레임워크 설정
- common: 공통 응답, 예외, 유틸리티

외부 시스템은 어댑터로 격리합니다. 토스 API 응답 타입을 업무 도메인 전반에 직접 노출하지 않습니다.

### 주석 규칙 (2026-12-15 사용자 요청)

개발 소스(백엔드 Java·MyBatis XML, 프론트 Vue·TypeScript)에는 한국어 주석을 충실히 답니다.

- 클래스·인터페이스: 역할, 책임, 누가 쓰는지, 지켜야 할 전제(예: 엔진은 DB를 모름)
- 공개 메서드: 하는 일, 입력·반환, 던지는 예외와 그때의 HTTP 응답(400/404/409)
- record·도메인 필드: 의미와 단위(원, 소수 비율, %, bp), 허용 값(상태 코드 등)
- 업무 규칙·계산식: 식 자체와 왜 그렇게 하는지(예: 갭 하락이면 시가로 손절 체결 = 실제보다 좋게 계산하지 않기 위해)
- 안전 검사: 검사 순서와 막는 이유
- 자명한 getter나 한 줄 대입에는 달지 않습니다. 코드를 바꾸면 주석도 함께 고칩니다.

## 5. 투자 실행 변경 절차

매매 실행 경로를 바꾸는 작업은 다음 순서를 지킵니다.

1. 실행 모드가 PAPER인지 확인합니다.
2. AI 사용 한도와 전체 중지 상태를 우선 검사합니다.
3. 시장 개장 여부와 시세 시간 정보를 검사합니다.
4. 전략 버전, 허용 종목, 투자 한도, 보유 수 제한, 현금 비중을 검증합니다.
5. 동일 실행·동일 신호의 중복 처리를 막습니다.
6. 판단 근거, 시세 시각, 전략 버전, 실행 결과 또는 중단 사유를 저장합니다.
7. 실계좌 주문은 PAPER 경로와 분리하고 별도 활성화 없이는 호출되지 않게 합니다.

AI 한도 초과 시 우회 호출이나 임의의 기본 분석으로 진행하지 않습니다. 한도 도달 사유를 기록하고 신규 매매 판단을 멈춥니다.

2026-12-15 구현: 1·2번은 `risk.ExecutionGuard.check()`, 3번은 `risk.MarketCalendar`(주말·등록 휴장일 제외, 일봉 확정 KST 20:30)와 최신 KOSPI 일봉 날짜 비교, 4번은 전략 설정 검증·제외 종목 필터·투자금 한도·최소 현금 비율, 5번은 `aim_execution.idempotency_key` UNIQUE와 `PaperRunService`의 프로세스 잠금, 6번은 `aim_execution.summary_json`(날짜별 후보·신호 수, 주문 근거), `aim_paper_order.rationale`, `aim_paper_fill`입니다. AI를 호출하는 코드는 호출 직전에 `ExecutionGuard.requireAiCallAllowed()`를 불러야 합니다.

## 6. 변경 시 문서와 전달 사항

모든 백엔드 변경은 관련 문서를 같은 변경으로 반영합니다.

- API 변경: 01-architecture.md의 API 계약 및 프론트 연동 설명
- 테이블/필드/인덱스 변경: 설계 문서의 데이터 모델과 DB 변경 이력
- 외부 API·권한·요청 제한 변경: 어댑터 설계와 설정 안내
- 실행/위험/AI 한도 변경: 실행 흐름과 안전 정책
- 실행 방법·의존성·프로파일 변경: 이 문서
- 모든 변경: 02-change-log.md에 날짜, 변경 요약, 영향, 검증 상태를 기록

완료 보고에는 변경 파일, 기능 범위, 수행한 검증과 미검증 항목을 구분해 적습니다. 사용자가 검증을 요청하지 않은 경우 자동으로 테스트를 실행하지 않습니다.