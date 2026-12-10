# 변경 이력

| 날짜 | 변경 | 영향 범위 | 검증 |
|---|---|---|---|
| 2026-11-25 | stock-be 초기 골격과 MariaDB/MyBatis 기반 설정 문서화 | Spring Boot 시작점, 상태 API, 공통 응답, 도메인 패키지 경계 | 빌드/테스트 미실행 |
| 2026-11-25 | 개발 절차서, 백엔드 설계서, 문서 갱신 규칙 작성 | docs/README.md, 개발 절차, 아키텍처 및 변경 이력 | 문서 파일 확인 |
| 2026-11-25 | 개발 로드맵 1단계: MariaDB 연결정보 환경변수화 및 핵심 스키마 초안 추가 | application.yml, dbscript/01_schema_core.sql, README.md | DB 미적용, 빌드/테스트 미실행 |

| 2026-11-25 | 1단계 DB 상세 설계: 6개 테이블 명세, Mermaid ERD, 관계·제약·인덱스 및 적용 절차 문서화 | docs/설계/01-database-schema.md 및 문서 인덱스/로드맵 | DDL은 미적용 상태로 명시 |

| 2026-11-25 | 2단계 도메인 접근 구현 초안: 전략·종목 CRUD 일부, 실행 이력 조회, AI 사용량 집계 API/Mapper | investment, ai, common/exception, mapper XML 및 설계/02-domain-api.md | DB 미적용, 빌드/테스트 미실행 |

| 2026-11-25 | 문서 폴더명을 화면 디자인과 혼동되지 않도록 한글 설계로 변경하고 링크 갱신 | docs/설계 및 문서 참조 | 문서 경로 확인 |
| 2026-11-25 | 3단계 토스증권 API 연결 사전 준비 절차와 착수 기준 문서화 | docs/설계/03-toss-api-prerequisites.md, README, 로드맵 | 공식 신청/인증/시세/약관 문서 링크 확인; API 연동 코드는 미착수 |
| 2026-11-25 | 토스 OAuth·시세·계좌 읽기 어댑터와 명시 실행형 연결 점검기 구현, 문서에서 인증 비밀값 제거 및 환경변수화; Spring Boot 4 JSON 의존성 정리 | market/toss, application.yml, pom.xml, JSON 사용 코드 및 설계 문서 | `mvn -q -DskipTests compile` 성공; 테스트와 실제 토스 호출은 미실행 |
| 2026-11-25 | Spring 자동 구성에 없는 `RestClient.Builder` 주입을 제거하고 프레임워크 기본 빌더로 직접 생성 | `TossApiConfiguration`, 설계/03-toss-api.md | `mvn -q -DskipTests compile` 성공; 토스 API 및 smoke check를 끈 상태로 Spring Boot 서버 기동 성공; 테스트 미실행 |
| 2026-11-25 | 읽기 전용 점검의 성공 조건을 국내·미국 현재가 2건과 계좌 1건 이상으로 강화하고 시크릿키 입력 절차 문서화 | `TossApiSmokeCheckRunner`, 설계/03-toss-api-prerequisites.md, 설계/03-toss-api.md | `mvn -q -DskipTests compile` 성공; 실제 API 호출은 사용자 로컬 설정 후 수행 |
| 2026-11-25 | 로컬 프로파일에 `.env.properties` 선택적 import 적용, Git 제외 파일과 안전한 예제 및 사용법 추가 | `application-local.yml`, `.env.example`, `.env.properties`, 설계 문서 | `mvn -q -DskipTests compile` 성공; 키와 smoke check를 끈 기본 서버 기동 성공; 실제 토스 호출은 미실행 |
| 2026-11-25 | `.env.properties` 인증값을 Windows DPAPI로 암호화하고 복호화·실행 스크립트를 추가 | `protect-local-secrets.ps1`, `run-local.ps1`, Toss 설정 검증, 설계 문서 | 기존 키를 출력 없이 DPAPI 암호화; 컴파일·기본 기동 확인 후 DPAPI 복호화로 읽기 전용 토스 점검 성공 (`priceRows=2`, `accountRows=1`); 주문 요청 없음 |
| 2026-11-25 | 토스 읽기 전용 API에 개인 Bearer 인증, 프로세스 요청 간격 및 429/Retry-After 전달 추가 | `market/toss` 컨트롤러·인증 인터셉터·요청 페이서, 공통 오류 응답, DPAPI 스크립트, 토스 설계/로드맵 | `mvn -q -DskipTests compile` 성공, PowerShell 스크립트 구문 확인 성공; 개인 토큰 미설정으로 브라우저 호출은 미확인 |
| 2026-11-25 | 토스 현재가·계좌 목록 응답을 내부 DTO로 변환하고 계좌번호 원문 마스킹 | `TossPriceQuote`, `TossAccountSummary`, 시세/계좌 서비스, 컨트롤러, smoke checker 및 설계 문서 | 컴파일 성공; 실제 조회로 시세 2건·계좌 1건·보유 조회 성공, 계좌번호 마스킹 확인; 계좌에 보유 항목이 없어 항목 DTO는 미구현 |
| 2026-11-25 | 로컬 DPAPI 토큰을 이용한 API 인증·읽기 경로 점검 후 3단계 상태 확정 | 토스 연동 설계/로드맵/아키텍처 문서 | 토큰 없는 요청 401, 인증 조회 `success=true`; 시세 실제 값·계좌번호·잔액을 출력하지 않음; 주문 호출 없음 |
| 2026-12-08 | 토대 검증: Docker 개발용 MariaDB(`docker-compose.dev.yml`) 추가 및 스키마 최초 적용, 2단계 API 실제 호출 검증 | `docker-compose.dev.yml`, `.env.example`, DB 설계/개발 절차/API 설계 문서 | MariaDB 11.4.14에 6개 테이블·CHECK·FK·UNIQUE·초기 PAPER 설정 적용 확인, 잘못된 시장 코드 INSERT가 CHECK로 거부됨; 전략·종목·실행·AI 사용량 API 28건 호출이 문서의 상태 코드대로 응답 |
| 2026-12-08 | 개인 Bearer 인증을 `/api/toss/**`에서 `/api/**` 전체로 확대(상태 확인 2개 경로 제외), 인터셉터를 `config` 패키지로 이동 | `config/ApiAccessInterceptor`, `config/ApiWebConfiguration`, 아키텍처·토스 설계 문서 | 단위 테스트; 실제 서버에서 토큰 없는 `/api/strategies` 401, `/api/system/health`·`/api/dashboard/summary` 200 확인 |
| 2026-12-08 | 전략 활성화 시 LIVE 버전을 먼저 거부하도록 수정(기존에는 기존 활성 버전만 꺼지고 활성 버전이 사라질 수 있었음) | `StrategyService.activatePaper` | 단위 테스트; 실제 DB에서 v1→v2 전환 시 활성 버전 1개만 남는 것 확인 |
| 2026-12-08 | 토스 연동 비활성·키 미설정 시 500 대신 503 `TOSS_NOT_CONFIGURED` 응답 | `TossApiProperties`, `TossApiException`, `GlobalExceptionHandler` | 실제 서버에서 토스 비활성 상태 `/api/toss/prices` 503 확인; 실제 토스 호출은 하지 않음 |
| 2026-12-08 | 첫 단위 테스트 18건 추가(`spring-boot-starter-test`) | 인증 인터셉터, 전략·종목·실행·AI 사용량 서비스 | `mvn -q test` 전부 통과; Mapper SQL은 DB 연결 API 호출로만 확인했고 자동 테스트는 없음 |
| 2026-12-08 | 3-1단계(전략·과거 데이터·백테스트) 추가 및 설계 초안: 한국 시장, 2~3거래일 주기, U1·U2·U4 / B1·B2·B4 / S1·S3 / M2 사용자 선택 반영 | 설계/04-backtest.md, dbscript/02_schema_market_data.sql, 로드맵, 아키텍처, 문서 목록 | 토스 캔들·종목 목록 API 공식 문서 확인; 신규 테이블 5개 개발용 MariaDB 적용, 잘못된 일봉(고가<저가) CHECK 거부 확인; 코드 미구현 |
| 2026-12-08 | 로드맵을 단계별 설계·개발·검증 체크리스트와 진행 요약 표로 재구성, 설계 문서에 흩어진 후속 항목을 로드맵으로 통합 | docs/03-roadmap.md, docs/README.md, 토스 사전 준비 체크리스트 | 요약 표 숫자와 체크 항목 수 일치를 스크립트로 확인; 실제 조회 성공으로 확인된 토스 사전 준비 3건 체크 |
| 2026-12-08 | 웹 화면 설계 추가: 진행 현황(로드맵 체크리스트), 모의·실투자 투자 현황·손익, 날짜·금액 매매 예약(운용 계획·수동 주문), 백테스트 결과. HTML 화면 설계도 작성 | 설계/05-web-screens.md, 설계/화면/screen-design.html, 로드맵 4·5·6·7·10단계 체크 항목, 아키텍처, 문서 목록 | 브라우저에서 5개 화면·모드 전환·주말 날짜 거부·확인 창 동작 확인, 콘솔 오류 없음; 진행 현황 데이터는 실제 로드맵, 손익 숫자는 예시; 코드 미구현 |
| 2026-12-08 | 진행 현황 화면 구현: 로드맵 Markdown 파서와 `GET /api/system/roadmap`(인증 없이 공개, 투자 데이터 없음), 프론트 `/progress` 화면과 메뉴 | `system.roadmap`, `ApiWebConfiguration`, stock_fe `ProgressView.vue`·api·router·layout, 로드맵·화면 설계·아키텍처·개발 절차 | 파서 테스트 4건(실제 로드맵 형식 검사 포함) 포함 전체 22건 통과; 프론트 `vue-tsc` 통과; 두 서버를 띄워 브라우저에서 실제 로드맵 표시 확인(26/131, 현재 3-1단계), 콘솔 오류 없음 |
| 2026-12-08 | 없는 경로 요청이 500 대신 404를 반환하도록 수정 | `GlobalExceptionHandler` | 실제 서버에서 `/` 404 확인 |
| 2026-12-08 | (stock_fe) 기존 type-check 실패 수정: `@types/node` 개발 의존성 추가, package-lock.json 생성 | stock_fe package.json | `npm run type-check` 통과 |
| 2026-12-08 | 시간대를 UTC에서 한국 시간(KST)으로 변경: 개발 DB 기본 시간대 `+09:00`·컨테이너 `TZ=Asia/Seoul`, Hikari 연결 초기화 `SET time_zone = '+09:00'`, JVM 기본 `Asia/Seoul`, dbscript 세션 시간대 `+09:00` | docker-compose.dev.yml, application.yml, StockApplication, dbscript 01·02, 스키마 설계·화면 설계·로드맵 1단계, CLAUDE.md | 컨테이너 재생성 후 `now()`와 기존 행이 KST로 읽힘(05:36→14:36) 확인, 컴파일·서버 기동 확인; 앱 연결로 DB 시각을 읽는 API 호출은 토큰 미설정이라 미검증 |
| 2026-12-08 | 문자 인코딩 점검·UTF-8 고정: 파일 101개와 DB 서버·DB·테이블은 이미 UTF-8(utf8mb4)이었음. Java 17 기본 인코딩(MS949) 대신 `-Dfile.encoding=UTF-8`(pom: 실행·테스트), 소스 인코딩 명시, Spring 요청·응답·로그 문자셋 UTF-8, 개발 DB `--skip-character-set-client-handshake`, `.ps1` 2개에 BOM 추가와 `run-local.ps1` 콘솔 UTF-8 출력, 두 저장소에 `.editorconfig` 추가 | pom.xml, application.yml, docker-compose.dev.yml, run-local.ps1, protect-local-secrets.ps1, .editorconfig(stock_be·stock_fe), 개발 절차, CLAUDE.md | DB 연결 문자셋 utf8mb4·한글 주석 정상 확인, 실행 중 JVM `-Dfile.encoding=UTF-8` 확인, 한글 API 응답 정상, ps1 2개 PowerShell 5.1 구문 분석 오류 0·한글 정상, 백엔드 컴파일·프론트 type-check 통과; `run-local.ps1` 실제 실행은 미검증 |
| 2026-12-08 | 로드맵에 완료된 작업 반영: 1단계 KST 적용·UTF-8 고정·적용 확인, 2단계 404 처리, 7단계 시각 표기 결정·프론트 타입 검사 수정 체크, 요약 표·현재 위치 갱신 | 03-roadmap.md, 진행 현황 화면 | `RoadmapParserTest` 통과, API·화면에서 25% (34/136) 표시 확인 |
| 2026-12-08 | 3-1단계 설계 확정(일봉 최근 3년, 호출 간격 0.5초). 토스 종목 목록·종목 정보·일봉·지수 일봉 어댑터와 과거 데이터 수집기(`marketdata`: 종목 마스터 → 지수 → 종목 일봉, 증분·수정주가 변경 시 재수집, 중지·이어받기) 추가. API `POST /api/market-data/collections`, `GET .../collections/latest`, `POST .../collections/stop`, `GET /api/market-data/summary`, 409 `ConflictException`, 설정 `stock.market-data.history-years`·`collect-on-start` | market.toss, marketdata, GlobalExceptionHandler, application.yml, 아키텍처·개발 절차·백테스트 설계·로드맵 | 컴파일, 단위 테스트 10건 통과. `run-local.ps1` 실제 실행과 한글 로그 정상 확인(앞 항목의 미검증 해소). 실제 수집은 토스가 현재가·종목 목록 모두 403 `TOSS_IP_NOT_ALLOWED`를 반환해 미검증(공인 IP 재등록 필요) |
| 2026-12-10 | 로컬 로그에서 `marketdata.mapper` SQL DEBUG 끔(수집 1회에 로그 194MB), 공인 IP 변경 반복 기록 | application-local.yml, 03-roadmap.md | 수집 재시도 시 로그 크기 정상 확인; 2026-12-10 수집은 403 `TOSS_IP_NOT_ALLOWED`로 미진행 |
| 2026-12-10 | 웹 화면 개발: 투자 종목·투자 전략·실행 이력·시장 데이터·시스템 관리 화면 구현, 투자 현황·매매 예약·백테스트 메뉴는 예정 안내. 개발 서버 프록시가 개인 토큰을 붙이는 방식(`stock_fe/run-local.ps1`, `vite.config.ts`, localhost 전용) 결정·적용. API `GET /api/system/status`(`system.status`) 추가. 미리보기 실행 설정(.claude/launch.json)을 두 `run-local.ps1`로 변경 | stock_fe(views 5개, api, utils/format, main.css, router, layout, run-local.ps1, vite.config.ts), stock_be system.status, 아키텍처·개발 절차·웹 화면 설계·로드맵 | 백엔드 컴파일, 프론트 type-check·build 통과, 운영 빌드에 토큰 문자열 없음, 브라우저에서 각 화면 실제 데이터 조회 확인. 쓰기 동작(등록·활성화·수집 시작)은 미검증 |
