-- 최고가 대비 하락 매도(S4, exit.trailingStopPct)를 위한 PAPER 보유 상태 추가 (2026-12-15)
-- 새로 만드는 개발 DB에는 자동 적용되고, 이미 있는 DB에는 한 번 직접 적용합니다. 여러 번 실행해도 안전합니다.
ALTER TABLE aim_paper_position
 ADD COLUMN IF NOT EXISTS peak_price DECIMAL(24,8) NULL COMMENT '매수 후 최고가. NULL이면 매수가로 봄' AFTER entry_day_index,
 ADD COLUMN IF NOT EXISTS trailing_active BOOLEAN NOT NULL DEFAULT FALSE COMMENT '보유 기간이 찼지만 상승 중이라 계속 보유' AFTER peak_price;
