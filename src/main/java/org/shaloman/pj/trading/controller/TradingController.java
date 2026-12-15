package org.shaloman.pj.trading.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.shaloman.pj.common.api.ApiResponse;
import org.shaloman.pj.investment.execution.domain.ExecutionRecord;
import org.shaloman.pj.investment.portfolio.dto.EquityPointView;
import org.shaloman.pj.investment.portfolio.dto.TradeView;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.OrderRequest;
import org.shaloman.pj.trading.service.OrderRequestService;
import org.shaloman.pj.trading.service.PaperRunService;
import org.shaloman.pj.trading.service.PlanService;
import org.shaloman.pj.trading.service.PortfolioService;
import org.springframework.web.bind.annotation.*;

/**
 * 5·6단계 API: 운용 계획, 수동 주문 예약, PAPER 수동 실행, 포트폴리오 조회.
 * 업무 규칙(검사·상태 전이)은 각 서비스에 있고, 여기서는 요청을 넘기고 결과를 {@link ApiResponse}로 감싸기만 합니다.
 * 모든 경로는 {@code ApiAccessInterceptor}의 Bearer 토큰 인증을 거칩니다.
 */
@RestController
@RequestMapping("/api")
public class TradingController {
    /** PAPER 수동 실행 요청. 화면이 버튼을 누를 때마다 새 멱등 키를 만듭니다. */
    public record RunRequest(@NotBlank @Size(max = 100) String idempotencyKey) {}

    private final PlanService plans;
    private final OrderRequestService orders;
    private final PaperRunService runs;
    private final PortfolioService portfolio;

    public TradingController(PlanService plans, OrderRequestService orders, PaperRunService runs, PortfolioService portfolio) {
        this.plans = plans;
        this.orders = orders;
        this.runs = runs;
        this.portfolio = portfolio;
    }

    /** 운용 계획 목록(최근 것부터). */
    @GetMapping("/investment-plans")
    public ApiResponse<List<InvestmentPlan>> plans() { return ApiResponse.success(plans.list()); }

    /** 운용 계획 만들기. 규칙 위반은 400, 진행 중 계획이 이미 있으면 409. */
    @PostMapping("/investment-plans")
    public ApiResponse<InvestmentPlan> createPlan(@Valid @RequestBody PlanService.CreatePlanRequest body) { return ApiResponse.success(plans.create(body)); }

    /** 진행 중 계획 중지(보유는 그대로, 대기 주문·예약은 취소). */
    @PostMapping("/investment-plans/{id}/stop")
    public ApiResponse<InvestmentPlan> stopPlan(@PathVariable long id) { return ApiResponse.success(plans.stop(id)); }

    /** 수동 주문 예약 목록. */
    @GetMapping("/order-requests")
    public ApiResponse<List<OrderRequest>> orderRequests() { return ApiResponse.success(orders.list()); }

    /** 수동 주문 예약 만들기. */
    @PostMapping("/order-requests")
    public ApiResponse<OrderRequest> createOrder(@Valid @RequestBody OrderRequestService.CreateOrderRequest body) { return ApiResponse.success(orders.create(body)); }

    /** 예약 취소(예약일 전까지만). */
    @PostMapping("/order-requests/{id}/cancel")
    public ApiResponse<OrderRequest> cancelOrder(@PathVariable long id) { return ApiResponse.success(orders.cancel(id)); }

    /** PAPER 수동 실행. 매일 일정과 같은 유스케이스이며, 같은 멱등 키로 다시 부르면 처음 결과를 돌려줍니다. */
    @PostMapping("/executions/paper-run")
    public ApiResponse<ExecutionRecord> run(@Valid @RequestBody RunRequest body) { return ApiResponse.success(runs.run("MANUAL", body.idempotencyKey())); }

    /** 투자 현황 요약(자산·손익·계획 정보). mode=PAPER만, LIVE는 404, 계획이 없으면 409. */
    @GetMapping("/portfolio/summary")
    public ApiResponse<Map<String, Object>> summary(@RequestParam String mode) { return ApiResponse.success(portfolio.summary(mode)); }

    /** 보유 종목(최근 종가 평가). */
    @GetMapping("/portfolio/holdings")
    public ApiResponse<List<Map<String, Object>>> holdings(@RequestParam String mode) { return ApiResponse.success(portfolio.holdings(mode)); }

    /** 일별 자산 곡선(기간 선택). */
    @GetMapping("/portfolio/equity")
    public ApiResponse<List<EquityPointView>> equity(@RequestParam String mode, @RequestParam(required = false) LocalDate from,
                                                     @RequestParam(required = false) LocalDate to) {
        return ApiResponse.success(portfolio.equity(mode, from, to));
    }

    /** 체결 내역(기간 선택, 최근 것부터). */
    @GetMapping("/portfolio/trades")
    public ApiResponse<List<TradeView>> trades(@RequestParam String mode, @RequestParam(required = false) LocalDate from,
                                               @RequestParam(required = false) LocalDate to) {
        return ApiResponse.success(portfolio.trades(mode, from, to));
    }
}
