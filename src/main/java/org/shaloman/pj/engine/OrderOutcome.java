package org.shaloman.pj.engine;

/**
 * 전날까지 정해 둔 주문({@link PendingOrder}) 하나를 오늘 처리한 결과입니다.
 * PAPER는 이 값으로 {@code aim_paper_order}와 수동 예약({@code aim_order_request})의 상태를 바꿉니다.
 *
 * @param order  처리한 주문
 * @param status FILLED(체결), CANCELLED(취소, reason에 사유), CARRIED(체결일에 거래가 없어 다음 거래일로 미룸. 매도만 해당)
 * @param trade  체결됐으면 그 체결, 아니면 null
 * @param reason 취소·이월 사유(사람이 읽는 문장). 체결이면 null
 */
public record OrderOutcome(PendingOrder order, String status, Trade trade, String reason) {}
