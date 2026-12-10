package org.shaloman.pj.system.status;

import org.shaloman.pj.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 시스템 관리 화면용 상태 API. 설정 정보가 들어 있어 개인 Bearer 토큰이 필요합니다(공개 경로 아님). */
@RestController
public class SystemStatusController {
    private final SystemStatusService service;

    public SystemStatusController(SystemStatusService service) {
        this.service = service;
    }

    @GetMapping("/api/system/status")
    public ApiResponse<SystemStatus> status() {
        return ApiResponse.success(service.status());
    }
}
