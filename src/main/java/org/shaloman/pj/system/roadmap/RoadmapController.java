package org.shaloman.pj.system.roadmap;

import org.shaloman.pj.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 개발 진행 현황(로드맵 체크리스트)을 읽기 전용으로 제공합니다. 투자·계좌 데이터는 없습니다. */
@RestController
public class RoadmapController {
    private final RoadmapService service;

    public RoadmapController(RoadmapService service) {
        this.service = service;
    }

    @GetMapping("/api/system/roadmap")
    public ApiResponse<Roadmap> roadmap() {
        return ApiResponse.success(service.read());
    }
}
