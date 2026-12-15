package org.shaloman.pj.trading.mapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.investment.portfolio.dto.EquityPointView;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.OrderRequest;
import org.shaloman.pj.trading.domain.PaperPosition;
import org.shaloman.pj.trading.domain.PaperState;

/**
 * 운용 계획·PAPER 계좌·수동 주문 예약 테이블 접근. SQL은 resources/mapper/trading/TradingMapper.xml.
 * "진행 중(open)" 계획 = 상태가 SCHEDULED 또는 ACTIVE인 계획입니다.
 */
@Mapper
public interface TradingMapper {
    // ── 운용 계획 ──
    /** 계획 저장. planId에 새 번호가 채워집니다. */
    int insertPlan(InvestmentPlan plan);
    InvestmentPlan findPlan(@Param("planId") long planId);
    /** 멱등 키로 찾기(같은 요청 재전송 확인). */
    InvestmentPlan findPlanByKey(@Param("key") String key);
    /** 모드의 진행 중 계획(없으면 null). */
    InvestmentPlan findOpenPlan(@Param("mode") String mode);
    /** 진행 중 계획을 행 잠금(SELECT … FOR UPDATE)으로 읽기. 실행 중 상태가 바뀌지 않게 할 때. */
    InvestmentPlan lockOpenPlan(@Param("mode") String mode);
    /** 가장 최근 계획(상태 무관). 투자 현황 화면이 끝난 계획도 보여 주기 위해. */
    InvestmentPlan findLatestPlan(@Param("mode") String mode);
    List<InvestmentPlan> findPlans();
    /** 상태·사유 변경. STOPPED/ENDED로 바꾸면 active_slot도 비워 새 계획을 만들 수 있게 됩니다. */
    int updatePlanStatus(@Param("planId") long planId, @Param("status") String status, @Param("stopReason") String stopReason);

    // ── PAPER 계좌 상태·보유 ──
    int insertState(PaperState state);
    PaperState findState(@Param("planId") long planId);
    int updateState(PaperState state);
    List<PaperPosition> findPositions(@Param("planId") long planId);
    /** 계획의 보유를 모두 지움(하루 처리 뒤 다시 넣기 전). */
    int deletePositions(@Param("planId") long planId);
    int insertPositions(@Param("rows") List<PaperPosition> rows);

    // ── PAPER 주문·체결·자산 ──
    /** 엔진이 정한 주문 저장(status DECIDED). row의 orderId에 새 번호가 채워집니다. */
    int insertPaperOrder(Map<String, Object> row);
    int updatePaperOrder(@Param("orderId") long orderId, @Param("status") String status, @Param("reason") String reason);
    /** 아직 체결 전(DECIDED/CARRIED) 주문을 모두 취소(계획 중지·종료 시). */
    int cancelDecidedOrders(@Param("planId") long planId, @Param("reason") String reason);
    /** 체결 저장. row의 fillId에 새 번호가 채워집니다. */
    int insertFill(Map<String, Object> row);
    /** 일별 자산 저장(같은 날이면 덮어씀). */
    int insertEquity(Map<String, Object> row);
    List<EquityPointView> findEquity(@Param("planId") long planId, @Param("from") LocalDate from, @Param("to") LocalDate to);
    List<Map<String, Object>> findFills(@Param("planId") long planId, @Param("from") LocalDate from, @Param("to") LocalDate to);
    /** 체결 합계(실현손익·수수료·세금). 투자 현황 요약용. */
    Map<String, Object> fillTotals(@Param("planId") long planId);
    /** 최근 이틀 자산(오늘 손익 계산용). */
    List<Map<String, Object>> lastTwoEquity(@Param("planId") long planId);
    /** 첫날 자산(비교 지수 기준값용). */
    Map<String, Object> firstEquity(@Param("planId") long planId);

    // ── 수동 주문 예약 ──
    int insertOrderRequest(OrderRequest request);
    OrderRequest findOrderRequest(@Param("requestId") long requestId);
    OrderRequest findOrderRequestByKey(@Param("key") String key);
    List<OrderRequest> findOrderRequests(@Param("limit") int limit);
    /** 계획의 그날 체결할 대기(SCHEDULED) 예약. 매도 먼저(side DESC). */
    List<OrderRequest> findDueOrderRequests(@Param("planId") long planId, @Param("day") LocalDate day);
    /** 예약일이 day보다 앞인데 아직 대기인 예약(휴장일 등으로 처리 못 한 것 → 실패 처리 대상). */
    List<OrderRequest> findOverdueOrderRequests(@Param("planId") long planId, @Param("day") LocalDate day);
    /** 계획의 대기 예약을 모두 취소(계획 중지·종료 시). */
    int cancelPlanRequests(@Param("planId") long planId, @Param("reason") String reason);
    int updateOrderRequest(@Param("requestId") long requestId, @Param("status") String status, @Param("reason") String reason, @Param("fillId") Long fillId);
}
