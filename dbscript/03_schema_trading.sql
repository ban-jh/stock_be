-- 3-1·4·5·6단계 테이블 (2026-12-15). 01·02 다음에 적용합니다. 이미 있는 개발 DB에도 다시 실행해도 안전하게 작성했습니다.
SET NAMES utf8mb4;

-- 3-1 백테스트: 비용 설정(ZERO/BASE/DOUBLE)
ALTER TABLE aim_backtest_run ADD COLUMN IF NOT EXISTS cost_mode VARCHAR(8) NOT NULL DEFAULT 'BASE' AFTER period_role;
ALTER TABLE aim_backtest_trade ADD COLUMN IF NOT EXISTS realized_pnl DECIMAL(24,4) NULL AFTER tax;

-- 2단계 전략: 같은 전략 코드에서 활성 버전은 하나만(enabled일 때만 코드 값을 갖는 계산 열에 UNIQUE)
ALTER TABLE aim_strategy ADD COLUMN IF NOT EXISTS enabled_code VARCHAR(64) AS (IF(enabled, strategy_code, NULL)) PERSISTENT;
CREATE UNIQUE INDEX IF NOT EXISTS uk_strategy_enabled ON aim_strategy(enabled_code);

-- 6단계 운용 계획. active_slot은 진행 중(SCHEDULED/ACTIVE)일 때만 mode 값을 가져 모드당 진행 계획을 하나로 제한합니다.
CREATE TABLE IF NOT EXISTS aim_investment_plan (
 plan_id BIGINT NOT NULL AUTO_INCREMENT,
 idempotency_key VARCHAR(100) NOT NULL,
 mode VARCHAR(8) NOT NULL,
 strategy_code VARCHAR(64) NOT NULL,
 strategy_version INT NOT NULL,
 start_date DATE NOT NULL,
 end_date DATE NULL,
 investment_amount DECIMAL(24,4) NOT NULL,
 loss_limit_rate DECIMAL(8,6) NULL COMMENT '투입금 대비 누적 손실 한도(소수). 0.1 = -10%에서 중지',
 status VARCHAR(12) NOT NULL,
 stop_reason VARCHAR(500) NULL,
 active_slot VARCHAR(8) NULL,
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(plan_id),
 UNIQUE KEY uk_plan_idempotency(idempotency_key),
 UNIQUE KEY uk_plan_active_slot(active_slot),
 CONSTRAINT ck_plan_mode CHECK(mode IN ('PAPER','LIVE')),
 CONSTRAINT ck_plan_status CHECK(status IN ('SCHEDULED','ACTIVE','STOPPED','ENDED')),
 CONSTRAINT ck_plan_amount CHECK(investment_amount > 0),
 CONSTRAINT ck_plan_dates CHECK(end_date IS NULL OR end_date >= start_date),
 CONSTRAINT ck_plan_loss CHECK(loss_limit_rate IS NULL OR (loss_limit_rate > 0 AND loss_limit_rate < 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='운용 계획(자동 매매 시작일·투자금)';

-- 5단계 PAPER 계좌 상태: 계획마다 하나. pending_json은 다음 거래일 시가에 체결할 주문 목록입니다.
CREATE TABLE IF NOT EXISTS aim_paper_state (
 plan_id BIGINT NOT NULL,
 cash DECIMAL(24,4) NOT NULL,
 day_index INT NOT NULL DEFAULT -1,
 last_processed_date DATE NULL,
 pending_json LONGTEXT NOT NULL,
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(plan_id),
 CONSTRAINT fk_paper_state_plan FOREIGN KEY(plan_id) REFERENCES aim_investment_plan(plan_id),
 CONSTRAINT ck_paper_state_pending CHECK(JSON_VALID(pending_json))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PAPER 현금·판단일 계산 상태';

CREATE TABLE IF NOT EXISTS aim_paper_position (
 plan_id BIGINT NOT NULL,
 symbol VARCHAR(32) NOT NULL,
 exchange_code VARCHAR(16) NOT NULL,
 quantity BIGINT NOT NULL,
 entry_price DECIMAL(24,8) NOT NULL COMMENT '슬리피지 반영 평균 매수가',
 entry_cost DECIMAL(24,4) NOT NULL COMMENT '매수 금액 + 매수 수수료',
 entry_date DATE NOT NULL,
 entry_day_index INT NOT NULL,
 source VARCHAR(8) NOT NULL DEFAULT 'SYSTEM',
 PRIMARY KEY(plan_id,symbol),
 CONSTRAINT fk_paper_position_plan FOREIGN KEY(plan_id) REFERENCES aim_investment_plan(plan_id),
 CONSTRAINT ck_paper_position_qty CHECK(quantity > 0),
 CONSTRAINT ck_paper_position_source CHECK(source IN ('SYSTEM','MANUAL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PAPER 보유';

-- 5단계 PAPER 주문(판단)과 체결. 판단일 종가 뒤 DECIDED → 다음 거래일 시가에 FILLED/CANCELLED, 거래 없으면 CARRIED(다음 날로)
CREATE TABLE IF NOT EXISTS aim_paper_order (
 order_id BIGINT NOT NULL AUTO_INCREMENT,
 plan_id BIGINT NOT NULL,
 execution_id CHAR(36) NOT NULL COMMENT '판단한 실행',
 symbol VARCHAR(32) NOT NULL,
 side VARCHAR(8) NOT NULL,
 budget DECIMAL(24,4) NULL COMMENT '매수 예산(원). 매도는 보유 전량',
 reason VARCHAR(32) NOT NULL,
 rationale VARCHAR(1000) NULL COMMENT '판단 근거(신호 값 등)',
 decided_on DATE NOT NULL COMMENT '판단에 쓴 일봉 날짜',
 status VARCHAR(12) NOT NULL,
 status_reason VARCHAR(500) NULL,
 source VARCHAR(8) NOT NULL DEFAULT 'SYSTEM',
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(order_id),
 KEY ix_paper_order_plan(plan_id,status),
 CONSTRAINT fk_paper_order_plan FOREIGN KEY(plan_id) REFERENCES aim_investment_plan(plan_id),
 CONSTRAINT fk_paper_order_execution FOREIGN KEY(execution_id) REFERENCES aim_execution(execution_id),
 CONSTRAINT ck_paper_order_side CHECK(side IN ('BUY','SELL')),
 CONSTRAINT ck_paper_order_status CHECK(status IN ('DECIDED','FILLED','CANCELLED','CARRIED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PAPER 주문(판단)';

CREATE TABLE IF NOT EXISTS aim_paper_fill (
 fill_id BIGINT NOT NULL AUTO_INCREMENT,
 plan_id BIGINT NOT NULL,
 execution_id CHAR(36) NOT NULL,
 symbol VARCHAR(32) NOT NULL,
 side VARCHAR(8) NOT NULL,
 trade_date DATE NOT NULL,
 quantity BIGINT NOT NULL,
 price DECIMAL(24,8) NOT NULL,
 commission DECIMAL(24,4) NOT NULL DEFAULT 0,
 tax DECIMAL(24,4) NOT NULL DEFAULT 0,
 realized_pnl DECIMAL(24,4) NULL,
 reason VARCHAR(32) NOT NULL,
 limit_down_flag BOOLEAN NOT NULL DEFAULT FALSE,
 rationale VARCHAR(1000) NULL,
 source VARCHAR(8) NOT NULL DEFAULT 'SYSTEM',
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(fill_id),
 KEY ix_paper_fill_plan(plan_id,trade_date),
 CONSTRAINT fk_paper_fill_plan FOREIGN KEY(plan_id) REFERENCES aim_investment_plan(plan_id),
 CONSTRAINT fk_paper_fill_execution FOREIGN KEY(execution_id) REFERENCES aim_execution(execution_id),
 CONSTRAINT ck_paper_fill_side CHECK(side IN ('BUY','SELL')),
 CONSTRAINT ck_paper_fill_qty CHECK(quantity > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PAPER 체결(전량 체결만, 부분 체결 없음)';

CREATE TABLE IF NOT EXISTS aim_paper_equity (
 plan_id BIGINT NOT NULL,
 trade_date DATE NOT NULL,
 cash DECIMAL(24,4) NOT NULL,
 holdings_value DECIMAL(24,4) NOT NULL,
 total_equity DECIMAL(24,4) NOT NULL,
 benchmark_value DECIMAL(24,8) NULL,
 PRIMARY KEY(plan_id,trade_date),
 CONSTRAINT fk_paper_equity_plan FOREIGN KEY(plan_id) REFERENCES aim_investment_plan(plan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PAPER 일별 자산';

-- 6단계 수동 주문 예약. 예약일 시가에 체결합니다(PAPER, 진행 중 운용 계획의 계좌).
CREATE TABLE IF NOT EXISTS aim_order_request (
 request_id BIGINT NOT NULL AUTO_INCREMENT,
 idempotency_key VARCHAR(100) NOT NULL,
 mode VARCHAR(8) NOT NULL,
 scheduled_date DATE NOT NULL,
 market_code VARCHAR(8) NOT NULL,
 symbol VARCHAR(32) NOT NULL,
 instrument_id BIGINT NOT NULL,
 side VARCHAR(8) NOT NULL,
 amount DECIMAL(24,4) NULL,
 quantity BIGINT NULL,
 sell_all BOOLEAN NOT NULL DEFAULT FALSE,
 price_type VARCHAR(8) NOT NULL DEFAULT 'OPEN',
 status VARCHAR(12) NOT NULL,
 failure_reason VARCHAR(500) NULL,
 plan_id BIGINT NULL,
 fill_id BIGINT NULL,
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(request_id),
 UNIQUE KEY uk_order_request_idempotency(idempotency_key),
 KEY ix_order_request_date(status,scheduled_date),
 CONSTRAINT fk_order_request_instrument FOREIGN KEY(instrument_id) REFERENCES aim_instrument(instrument_id),
 CONSTRAINT ck_order_request_mode CHECK(mode IN ('PAPER','LIVE')),
 CONSTRAINT ck_order_request_side CHECK(side IN ('BUY','SELL')),
 CONSTRAINT ck_order_request_price CHECK(price_type IN ('OPEN')),
 CONSTRAINT ck_order_request_status CHECK(status IN ('SCHEDULED','EXECUTED','FAILED','CANCELLED')),
 CONSTRAINT ck_order_request_size CHECK((side='BUY' AND amount > 0 AND quantity IS NULL AND sell_all=FALSE)
   OR (side='SELL' AND amount IS NULL AND ((sell_all=TRUE AND quantity IS NULL) OR (sell_all=FALSE AND quantity > 0))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='수동 주문 예약';

-- 4단계 휴장일. 주말은 코드에서 제외하고, 평일 휴장일은 이 표에 사용자가 등록합니다(출처는 사용자 결정).
CREATE TABLE IF NOT EXISTS aim_market_holiday (
 market_code VARCHAR(8) NOT NULL,
 holiday_date DATE NOT NULL,
 description VARCHAR(200) NULL,
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(market_code,holiday_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='평일 휴장일';

-- 4단계 설정. 한도 값은 사용자가 정하기 전까지 비워 둡니다(빈 값이면 계획 등록을 거부).
INSERT INTO aim_system_setting(setting_key,setting_value,description) VALUES
 ('execution.kill_switch','false','전체 중지. true면 모든 신규 매매 판단과 수동 주문 체결을 멈춤'),
 ('execution.kill_switch_reason','','전체 중지 사유'),
 ('risk.plan_min_amount','','운용 계획 투자금 최소(원). 비어 있으면 계획 등록 거부'),
 ('risk.plan_max_amount','','운용 계획 투자금 최대(원). 비어 있으면 계획 등록 거부'),
 ('risk.order_max_amount','','수동 매수 1건 최대 금액(원). 비어 있으면 수동 매수 거부'),
 ('schedule.enabled','false','매일 자동 수집·PAPER 판단 일정 사용 여부')
ON DUPLICATE KEY UPDATE setting_key=VALUES(setting_key);
