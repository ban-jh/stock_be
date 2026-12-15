package org.shaloman.pj.system.status;

import java.time.LocalDateTime;

/**
 * 시스템 관리 화면용 실제 상태. 설정값과 DB 확인 결과만 담고 비밀값(키·토큰)은 담지 않습니다.
 * executionEnabled·killSwitchActive는 DB 설정(aim_system_setting) 값입니다.
 * tossConfigured는 키가 들어 있는지 여부일 뿐 토스 연결 성공을 뜻하지 않습니다.
 */
public record SystemStatus(String executionMode, boolean executionEnabled, boolean killSwitchActive,
                           boolean tossEnabled, boolean tossConfigured, long tossMinRequestIntervalMillis,
                           int aiMonthlyCallLimit, long aiCallsThisMonth,
                           boolean databaseReachable, String databaseTimeZone, LocalDateTime databaseTime,
                           LocalDateTime serverTime, int marketDataHistoryYears) {}
