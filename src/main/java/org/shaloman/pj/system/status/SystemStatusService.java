package org.shaloman.pj.system.status;

import org.shaloman.pj.ai.domain.AiUsageDaily;
import org.shaloman.pj.ai.service.AiUsageService;
import org.shaloman.pj.market.toss.config.TossApiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.shaloman.pj.system.setting.SettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

/** 설정과 DB를 직접 확인해 시스템 상태를 만듭니다. 고정값을 돌려주지 않습니다. */
@Service
public class SystemStatusService {
    private static final Logger log = LoggerFactory.getLogger(SystemStatusService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;
    private final TossApiProperties toss;
    private final AiUsageService aiUsage;
    private final String executionMode;
    private final SettingService settings;
    private final int aiMonthlyCallLimit;
    private final int historyYears;

    public SystemStatusService(JdbcTemplate jdbc, SettingService settings, TossApiProperties toss, AiUsageService aiUsage,
                               @Value("${stock.execution.mode:PAPER}") String executionMode,
                               @Value("${stock.ai.monthly-call-limit:0}") int aiMonthlyCallLimit,
                               @Value("${stock.market-data.history-years:3}") int historyYears) {
        this.jdbc = jdbc;
        this.toss = toss;
        this.aiUsage = aiUsage;
        this.executionMode = executionMode;
        this.settings = settings;
        this.aiMonthlyCallLimit = aiMonthlyCallLimit;
        this.historyYears = historyYears;
    }

    public SystemStatus status() {
        boolean reachable = false;
        String timeZone = null;
        LocalDateTime dbTime = null;
        long aiCalls = 0;
        try {
            Map<String, Object> row = jdbc.queryForMap("SELECT @@session.time_zone AS tz, NOW() AS now_time");
            timeZone = String.valueOf(row.get("tz"));
            Object now = row.get("now_time");
            dbTime = now instanceof LocalDateTime t ? t : now instanceof java.sql.Timestamp ts ? ts.toLocalDateTime() : null;
            reachable = true;
            LocalDate today = LocalDate.now(KST);
            aiCalls = aiUsage.findRange(today.withDayOfMonth(1), today).stream()
                    .mapToLong(u -> u.getCallCount() == null ? 0 : u.getCallCount()).sum();
        } catch (RuntimeException exception) {
            log.warn("시스템 상태 확인 중 DB 조회 실패: {}", exception.getClass().getSimpleName());
        }
        boolean configured = notBlank(toss.clientId()) && notBlank(toss.clientSecret());
        boolean enabled = false, kill = false;
        try {
            enabled = settings.flag(SettingService.EXECUTION_ENABLED);
            kill = settings.flag(SettingService.KILL_SWITCH);
        } catch (RuntimeException ignored) {
            // DB가 없으면 꺼진 것으로 표시합니다.
        }
        return new SystemStatus(executionMode, enabled, kill, toss.enabled(), configured,
                toss.minRequestIntervalMillis(), aiMonthlyCallLimit, aiCalls, reachable, timeZone, dbTime,
                LocalDateTime.now(KST), historyYears);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
