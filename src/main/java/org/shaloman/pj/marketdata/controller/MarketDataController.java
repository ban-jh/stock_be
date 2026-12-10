package org.shaloman.pj.marketdata.controller;

import jakarta.validation.Valid;
import org.shaloman.pj.common.api.ApiResponse;
import org.shaloman.pj.marketdata.domain.CollectionStatus;
import org.shaloman.pj.marketdata.dto.MarketDataSummary;
import org.shaloman.pj.marketdata.dto.StartCollectionRequest;
import org.shaloman.pj.marketdata.mapper.DailyCandleMapper;
import org.shaloman.pj.marketdata.mapper.StockMasterMapper;
import org.shaloman.pj.marketdata.service.MarketDataCollectionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 백테스트용 시장 데이터 수집과 현황 조회 API. 개인 Bearer 토큰이 필요합니다. */
@RestController
@RequestMapping("/api/market-data")
public class MarketDataController {
    private final MarketDataCollectionService service;
    private final StockMasterMapper stockMasterMapper;
    private final DailyCandleMapper dailyCandleMapper;

    public MarketDataController(MarketDataCollectionService service, StockMasterMapper stockMasterMapper,
                                DailyCandleMapper dailyCandleMapper) {
        this.service = service;
        this.stockMasterMapper = stockMasterMapper;
        this.dailyCandleMapper = dailyCandleMapper;
    }

    /** 수집을 백그라운드로 시작하고 곧바로 202와 작업 상태를 돌려줍니다. */
    @PostMapping("/collections")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<CollectionStatus> start(@Valid @RequestBody StartCollectionRequest request) {
        return ApiResponse.success(service.start(request.targets()));
    }

    /** 가장 최근 작업 상태. 서버 재시작 후 아직 실행한 적이 없으면 data가 null입니다. */
    @GetMapping("/collections/latest")
    public ApiResponse<CollectionStatus> latest() {
        return ApiResponse.success(service.latest());
    }

    @PostMapping("/collections/stop")
    public ApiResponse<CollectionStatus> stop() {
        return ApiResponse.success(service.requestStop());
    }

    @GetMapping("/summary")
    public ApiResponse<MarketDataSummary> summary() {
        return ApiResponse.success(new MarketDataSummary(stockMasterMapper.countByStatus(), dailyCandleMapper.coverage()));
    }
}
