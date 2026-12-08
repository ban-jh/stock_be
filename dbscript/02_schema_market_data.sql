-- 3-1단계: 종목 마스터, 일봉, 백테스트 결과. 설계는 docs/설계/04-backtest.md.
-- 01_schema_core.sql 다음에 적용합니다. DROP하지 않습니다.
SET NAMES utf8mb4;
SET time_zone = '+09:00';

CREATE TABLE IF NOT EXISTS aim_stock_master (
 market_code VARCHAR(8) NOT NULL COMMENT '내부 시장 코드 KR/US',
 symbol VARCHAR(32) NOT NULL,
 exchange_code VARCHAR(16) NOT NULL COMMENT '토스 market 값 KOSPI/KOSDAQ 등',
 display_name VARCHAR(160) NOT NULL,
 security_type VARCHAR(32) NOT NULL COMMENT '토스 securityType STOCK/ETF/REIT 등',
 common_share BOOLEAN NULL,
 listing_status VARCHAR(16) NOT NULL COMMENT 'SCHEDULED/ACTIVE/DELISTED',
 trading_suspended BOOLEAN NULL,
 fetched_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(market_code,symbol),
 KEY ix_stock_master_filter(exchange_code,security_type,listing_status),
 CONSTRAINT ck_stock_master_market CHECK(market_code IN ('KR','US')),
 CONSTRAINT ck_stock_master_status CHECK(listing_status IN ('SCHEDULED','ACTIVE','DELISTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='토스 전체 종목 목록 스냅샷';

CREATE TABLE IF NOT EXISTS aim_daily_candle (
 market_code VARCHAR(8) NOT NULL,
 symbol VARCHAR(32) NOT NULL COMMENT '종목 코드 또는 지수 코드',
 trade_date DATE NOT NULL COMMENT '현지(KST) 거래일',
 open_price DECIMAL(24,8) NOT NULL,
 high_price DECIMAL(24,8) NOT NULL,
 low_price DECIMAL(24,8) NOT NULL,
 close_price DECIMAL(24,8) NOT NULL,
 volume DECIMAL(24,4) NOT NULL,
 currency_code CHAR(3) NOT NULL,
 adjusted BOOLEAN NOT NULL DEFAULT TRUE COMMENT '수정주가 여부',
 is_index BOOLEAN NOT NULL DEFAULT FALSE COMMENT '지수 일봉이면 TRUE',
 fetched_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(market_code,symbol,trade_date),
 KEY ix_daily_candle_date(trade_date),
 CONSTRAINT ck_daily_candle_market CHECK(market_code IN ('KR','US')),
 CONSTRAINT ck_daily_candle_prices CHECK(open_price > 0 AND high_price > 0 AND low_price > 0 AND close_price > 0 AND high_price >= low_price),
 CONSTRAINT ck_daily_candle_volume CHECK(volume >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='일봉(수정주가). 수정주가 변경 시 종목 전체를 다시 받음';

CREATE TABLE IF NOT EXISTS aim_backtest_run (
 run_id CHAR(36) NOT NULL,
 strategy_code VARCHAR(64) NOT NULL,
 strategy_version INT NOT NULL,
 config_json LONGTEXT NOT NULL COMMENT '실행 당시 전략 설정 사본',
 start_date DATE NOT NULL,
 end_date DATE NOT NULL,
 period_role VARCHAR(16) NOT NULL DEFAULT 'FULL' COMMENT 'IN_SAMPLE/OUT_OF_SAMPLE/FULL',
 initial_cash DECIMAL(24,4) NOT NULL,
 status VARCHAR(16) NOT NULL,
 metrics_json LONGTEXT NULL,
 data_notes_json LONGTEXT NULL COMMENT '생존 편향 종목 수 등 데이터 한계',
 started_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 finished_at TIMESTAMP(3) NULL,
 error_message VARCHAR(1000) NULL,
 PRIMARY KEY(run_id),
 KEY ix_backtest_run_strategy(strategy_code,strategy_version,started_at),
 CONSTRAINT ck_backtest_run_dates CHECK(end_date >= start_date),
 CONSTRAINT ck_backtest_run_role CHECK(period_role IN ('IN_SAMPLE','OUT_OF_SAMPLE','FULL')),
 CONSTRAINT ck_backtest_run_status CHECK(status IN ('RUNNING','COMPLETED','FAILED')),
 CONSTRAINT ck_backtest_run_cash CHECK(initial_cash > 0),
 CONSTRAINT ck_backtest_run_config CHECK(JSON_VALID(config_json)),
 CONSTRAINT ck_backtest_run_metrics CHECK(metrics_json IS NULL OR JSON_VALID(metrics_json)),
 CONSTRAINT ck_backtest_run_notes CHECK(data_notes_json IS NULL OR JSON_VALID(data_notes_json))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='백테스트 실행';

CREATE TABLE IF NOT EXISTS aim_backtest_trade (
 trade_id BIGINT NOT NULL AUTO_INCREMENT,
 run_id CHAR(36) NOT NULL,
 symbol VARCHAR(32) NOT NULL,
 side VARCHAR(8) NOT NULL,
 trade_date DATE NOT NULL,
 quantity DECIMAL(24,8) NOT NULL,
 price DECIMAL(24,8) NOT NULL COMMENT '슬리피지 반영 체결가',
 commission DECIMAL(24,4) NOT NULL DEFAULT 0,
 tax DECIMAL(24,4) NOT NULL DEFAULT 0,
 reason VARCHAR(32) NOT NULL COMMENT 'ENTRY/HOLD_PERIOD/STOP_LOSS/END_OF_TEST',
 limit_down_flag BOOLEAN NOT NULL DEFAULT FALSE COMMENT '하한가 부근 마감일의 손절 체결',
 PRIMARY KEY(trade_id),
 KEY ix_backtest_trade_run(run_id,trade_date),
 CONSTRAINT fk_backtest_trade_run FOREIGN KEY(run_id) REFERENCES aim_backtest_run(run_id),
 CONSTRAINT ck_backtest_trade_side CHECK(side IN ('BUY','SELL')),
 CONSTRAINT ck_backtest_trade_qty CHECK(quantity > 0),
 CONSTRAINT ck_backtest_trade_price CHECK(price > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='백테스트 가상 체결';

CREATE TABLE IF NOT EXISTS aim_backtest_equity (
 run_id CHAR(36) NOT NULL,
 trade_date DATE NOT NULL,
 cash DECIMAL(24,4) NOT NULL,
 holdings_value DECIMAL(24,4) NOT NULL,
 total_equity DECIMAL(24,4) NOT NULL,
 benchmark_value DECIMAL(24,8) NULL COMMENT '같은 날 비교 지수 종가',
 PRIMARY KEY(run_id,trade_date),
 CONSTRAINT fk_backtest_equity_run FOREIGN KEY(run_id) REFERENCES aim_backtest_run(run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='백테스트 일별 자산';
