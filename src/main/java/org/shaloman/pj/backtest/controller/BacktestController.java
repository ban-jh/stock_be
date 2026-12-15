package org.shaloman.pj.backtest.controller;

import jakarta.validation.Valid;
import java.util.List;
import org.shaloman.pj.backtest.dto.BacktestDetailView;
import org.shaloman.pj.backtest.dto.BacktestRunView;
import org.shaloman.pj.backtest.dto.CreateBacktestRequest;
import org.shaloman.pj.backtest.service.BacktestService;
import org.shaloman.pj.common.api.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 백테스트 실행·조회 API. 업무 규칙은 {@link BacktestService}에 있고 여기서는 요청을 넘기기만 합니다.
 * 실행은 비동기이며 status가 RUNNING → SUCCEEDED/FAILED로 바뀝니다. 화면은 RUNNING이면 5초마다 목록을 다시 읽습니다.
 */
@RestController
@RequestMapping("/api/backtests")
public class BacktestController {
    private final BacktestService service;

    public BacktestController(BacktestService service) { this.service = service; }

    /** 실행 시작. 즉시 202와 RUNNING 요약을 돌려줍니다. 이미 실행 중이면 409, 설정·기간이 틀리면 400. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<BacktestRunView> start(@Valid @RequestBody CreateBacktestRequest request) { return ApiResponse.success(service.start(request)); }

    /** 최근 실행 목록(최대 100건). */
    @GetMapping
    public ApiResponse<List<BacktestRunView>> list() { return ApiResponse.success(service.list()); }

    /** 실행 하나의 상세(자산 곡선, 체결, 민감도, 설정, 데이터 메모). 없으면 404. */
    @GetMapping("/{runId}")
    public ApiResponse<BacktestDetailView> detail(@PathVariable String runId) { return ApiResponse.success(service.detail(runId)); }
}
