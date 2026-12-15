package org.shaloman.pj.engine;

import java.time.LocalDate;

/**
 * 가상 체결 한 건입니다. 백테스트는 {@code aim_backtest_trade}, PAPER는 {@code aim_paper_fill}에 저장합니다.
 *
 * @param symbol        종목코드
 * @param side          BUY 또는 SELL
 * @param tradeDate     체결일
 * @param quantity      체결 주식 수(정수)
 * @param price         슬리피지를 반영한 체결가(원)
 * @param commission    수수료(원) = 체결 금액 × 수수료율
 * @param tax           매도 세금(원). 매수는 0
 * @param reason        ENTRY(매수 신호), HOLD_PERIOD(보유 기간 만료 매도), STOP_LOSS(손절), TRAILING_STOP(최고가 대비 하락 매도), TAKE_PROFIT(목표 수익 매도), RANK_OUT(순위 밖 교체 매도), END_OF_TEST(백테스트 마지막 날 정리), MANUAL(수동 주문)
 * @param limitDownFlag 손절일 종가가 전일 대비 −29% 이하(하한가 부근)였는지. 실제로는 팔리지 않았을 수 있다는 표시
 * @param realizedPnl   매도의 실현손익(원) = (매도 금액 − 수수료 − 세금) − (매수 금액 + 매수 수수료). 매수는 null
 * @param note          사람이 읽는 판단 근거(예: 신호 값). 없으면 null
 */
public record Trade(String symbol, String side, LocalDate tradeDate, long quantity, double price,
                    double commission, double tax, String reason, boolean limitDownFlag, Double realizedPnl,
                    String note) {}
