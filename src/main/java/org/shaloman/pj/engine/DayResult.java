package org.shaloman.pj.engine;

import java.time.LocalDate;
import java.util.List;

/**
 * {@link StrategyEngine#processDay} 하루 처리 결과입니다. 백테스트는 자산·체결만 쓰고,
 * PAPER는 모든 필드를 DB(체결, 주문 상태, 새 주문, 실행 근거)에 저장합니다.
 *
 * @param date          처리한 거래일
 * @param cash          장 마감 후 현금(원)
 * @param holdingsValue 장 마감 후 보유 평가액(종가 기준, 원)
 * @param totalEquity   총자산(원)
 * @param trades        오늘 일어난 모든 체결(전날 주문 체결 + 손절)
 * @param outcomes      전날까지 정해 둔 주문 각각의 처리 결과(체결·취소·이월)
 * @param newOrders     오늘 종가 뒤에 정한, 다음 거래일 시가에 체결할 주문
 * @param decisionDay   오늘이 판단일(리밸런싱 날)이었는지
 * @param decisions     사람이 읽을 판단 근거(예: 후보·신호 수, 건너뛴 이유)
 */
public record DayResult(LocalDate date, double cash, double holdingsValue, double totalEquity,
                        List<Trade> trades, List<OrderOutcome> outcomes, List<PendingOrder> newOrders,
                        boolean decisionDay, List<String> decisions) {}
