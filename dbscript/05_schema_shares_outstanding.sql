-- 시가총액(대형주) 계산을 위한 발행주식수 추가 (2026-12-15)
-- 새로 만드는 개발 DB에는 자동 적용되고, 이미 있는 DB에는 한 번 직접 적용합니다. 여러 번 실행해도 안전합니다.
SET NAMES utf8mb4;
ALTER TABLE aim_stock_master
 ADD COLUMN IF NOT EXISTS shares_outstanding DECIMAL(24,0) NULL COMMENT '발행주식수(수집 시점 값, 과거 이력 아님). NULL이면 아직 받지 않음' AFTER trading_suspended;
