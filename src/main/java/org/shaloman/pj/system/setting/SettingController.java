package org.shaloman.pj.system.setting;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.shaloman.pj.common.api.ApiResponse;
import org.shaloman.pj.risk.MarketCalendar;
import org.springframework.web.bind.annotation.*;

/**
 * 시스템 설정(실행 사용, 투자금 한도, 일정), 전체 중지, 평일 휴장일 API입니다(시스템 관리 화면).
 * 검사 규칙과 DB 처리는 {@link SettingService}에 있고, 여기서는 요청을 넘기고 최신 상태를 돌려주기만 합니다.
 * 실행 모드(PAPER/LIVE)는 여기서 바꿀 수 없습니다.
 */
@RestController
@RequestMapping("/api/system")
public class SettingController {
    /** 설정 변경 요청. 빈 문자열은 "정하지 않음"으로 되돌리기. */
    public record SettingUpdate(@NotNull @Size(max = 100) String value) {}
    /** 전체 중지 요청. reason은 켤 때만 저장. */
    public record KillSwitchRequest(boolean active, @Size(max = 300) String reason) {}
    /** 휴장일 추가 요청. */
    public record HolidayRequest(@NotNull LocalDate holidayDate, @Size(max = 200) String description) {}

    private final SettingService settings;

    public SettingController(SettingService settings) { this.settings = settings; }

    /** 바꿀 수 있는 설정과 전체 중지 상태. */
    @GetMapping("/settings")
    public ApiResponse<Map<String, Object>> list() {
        return ApiResponse.success(settings.editableView());
    }

    /** 설정 하나 변경. 규칙에 맞지 않으면 400. 바뀐 뒤 전체 설정을 돌려줍니다. */
    @PutMapping("/settings/{key}")
    public ApiResponse<Map<String, Object>> update(@PathVariable String key, @Valid @RequestBody SettingUpdate body) {
        settings.update(key, body.value());
        return list();
    }

    /** 전체 중지. 켜면 자동 판단과 수동 주문 체결이 모두 멈춥니다. 끄는 것도 사용자만 합니다. */
    @PostMapping("/kill-switch")
    public ApiResponse<Map<String, Object>> killSwitch(@Valid @RequestBody KillSwitchRequest body) {
        settings.setKillSwitch(body.active(), body.reason());
        return list();
    }

    /** 평일 휴장일 목록. year를 비우면 올해(KST). */
    @GetMapping("/holidays")
    public ApiResponse<List<Map<String, Object>>> holidays(@RequestParam(required = false) Integer year) {
        int y = year == null ? LocalDate.now(MarketCalendar.KST).getYear() : year;
        return ApiResponse.success(settings.holidays(y));
    }

    /** 휴장일 추가(이미 있으면 설명만 변경). 그 해 목록을 돌려줍니다. */
    @PostMapping("/holidays")
    public ApiResponse<List<Map<String, Object>>> addHoliday(@Valid @RequestBody HolidayRequest body) {
        settings.addHoliday(body.holidayDate(), body.description());
        return holidays(body.holidayDate().getYear());
    }

    /** 휴장일 삭제. 그 해 목록을 돌려줍니다. */
    @DeleteMapping("/holidays/{date}")
    public ApiResponse<List<Map<String, Object>>> removeHoliday(@PathVariable LocalDate date) {
        settings.removeHoliday(date);
        return holidays(date.getYear());
    }
}
