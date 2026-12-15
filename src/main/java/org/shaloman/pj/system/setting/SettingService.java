package org.shaloman.pj.system.setting;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 시스템 설정({@code aim_system_setting})과 평일 휴장일({@code aim_market_holiday})을 읽고 씁니다.
 * <p>
 * 값이 비어 있으면 "사용자가 아직 정하지 않음"으로 봅니다. 투자 한도처럼 사용자가 정해야 하는 값은
 * 기본값을 채우지 않고, 비어 있으면 그 값을 쓰는 기능(운용 계획 저장, 수동 매수)이 거부됩니다.
 * 비밀값(키·토큰)은 이 테이블에 저장하지 않습니다.
 */
@Service
public class SettingService {
    /** 전체 중지 스위치(true/false). 켜지면 모든 PAPER 실행과 수동 주문을 막습니다. */
    public static final String KILL_SWITCH = "execution.kill_switch";
    /** 전체 중지를 켠 이유(사람이 읽는 문장). 끄면 비웁니다. */
    public static final String KILL_SWITCH_REASON = "execution.kill_switch_reason";
    /** PAPER 실행 사용(true/false). 꺼져 있으면 자동·수동 PAPER 판단이 모두 "실행 사용 꺼짐"으로 멈춥니다. */
    public static final String EXECUTION_ENABLED = "execution.enabled";
    /** 운용 계획 투자금 최소(원). */
    public static final String PLAN_MIN = "risk.plan_min_amount";
    /** 운용 계획 투자금 최대(원). */
    public static final String PLAN_MAX = "risk.plan_max_amount";
    /** 수동 매수 1건 최대 금액(원). */
    public static final String ORDER_MAX = "risk.order_max_amount";
    /** 매일 자동 일정(평일 저녁 수집·PAPER 판단) 사용(true/false). */
    public static final String SCHEDULE_ENABLED = "schedule.enabled";
    /** 화면에서 바꿀 수 있는 키. 실행 모드(execution.mode)는 여기서 바꾸지 않습니다(설정 파일, PAPER 고정). */
    public static final List<String> EDITABLE = List.of(EXECUTION_ENABLED, PLAN_MIN, PLAN_MAX, ORDER_MAX, SCHEDULE_ENABLED);

    private final JdbcTemplate jdbc;

    public SettingService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 설정 값 문자열. 행이 없으면 null. */
    public String get(String key) {
        List<String> v = jdbc.queryForList("SELECT setting_value FROM aim_system_setting WHERE setting_key=?", String.class, key);
        return v.isEmpty() ? null : v.get(0);
    }

    /** true/false 설정. 값이 "true"일 때만 true(없거나 다른 값이면 false = 안전한 쪽). */
    public boolean flag(String key) { return "true".equalsIgnoreCase(get(key)); }

    /** 숫자 설정(원). 비어 있거나 숫자가 아니면 null(= 사용자가 아직 정하지 않음). */
    public BigDecimal amount(String key) {
        String v = get(key);
        if (v == null || v.isBlank()) return null;
        try {
            return new BigDecimal(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 값을 저장합니다(없으면 추가, 있으면 덮어씀). 검사 없이 저장하므로 화면 입력은 {@link #update}를 씁니다. */
    public void put(String key, String value) {
        jdbc.update("INSERT INTO aim_system_setting(setting_key,setting_value) VALUES(?,?) ON DUPLICATE KEY UPDATE setting_value=VALUES(setting_value)", key, value);
    }

    /** 모든 설정(키 이름순). */
    public Map<String, String> all() {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT setting_key, setting_value FROM aim_system_setting ORDER BY setting_key", rs -> { out.put(rs.getString(1), rs.getString(2)); });
        return out;
    }

    /**
     * 화면에 보여 줄 설정: 바꿀 수 있는 키 + 전체 중지 상태. 행이 없으면 빈 값(중지는 false)으로 채웁니다.
     */
    public Map<String, Object> editableView() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, String> all = all();
        for (String key : EDITABLE) out.put(key, all.getOrDefault(key, ""));
        out.put(KILL_SWITCH, all.getOrDefault(KILL_SWITCH, "false"));
        out.put(KILL_SWITCH_REASON, all.getOrDefault(KILL_SWITCH_REASON, ""));
        return out;
    }

    /**
     * 화면에서 설정 하나를 바꿉니다.
     * <ul>
     *   <li>{@code *.enabled}: "true" 또는 "false"만</li>
     *   <li>금액: 빈 값(= 정하지 않음으로 되돌림) 또는 0보다 큰 숫자. "1000000.00"은 "1000000"으로 정리해 저장</li>
     *   <li>투자금 최소가 최대보다 크면 거부</li>
     * </ul>
     *
     * @throws IllegalArgumentException 바꿀 수 없는 키이거나 값이 규칙에 맞지 않을 때(API는 400)
     */
    public void update(String key, String rawValue) {
        if (!EDITABLE.contains(key)) throw new IllegalArgumentException("바꿀 수 없는 설정입니다: " + key);
        String v = rawValue.trim();
        if (key.endsWith(".enabled")) {
            if (!v.equals("true") && !v.equals("false")) throw new IllegalArgumentException(key + "는 true 또는 false입니다.");
        } else if (!v.isEmpty()) {
            BigDecimal n;
            try { n = new BigDecimal(v); } catch (NumberFormatException e) { throw new IllegalArgumentException(key + "는 원 단위 숫자입니다."); }
            if (n.signum() <= 0) throw new IllegalArgumentException(key + "는 0보다 커야 합니다.");
            v = n.stripTrailingZeros().toPlainString();
        }
        // 바꾸려는 값과 이미 저장된 다른 쪽 값을 함께 비교
        BigDecimal min = PLAN_MIN.equals(key) && !v.isEmpty() ? new BigDecimal(v) : amount(PLAN_MIN);
        BigDecimal max = PLAN_MAX.equals(key) && !v.isEmpty() ? new BigDecimal(v) : amount(PLAN_MAX);
        if (PLAN_MIN.equals(key) && v.isEmpty()) min = null;
        if (PLAN_MAX.equals(key) && v.isEmpty()) max = null;
        if (min != null && max != null && min.compareTo(max) > 0) throw new IllegalArgumentException("투자금 최소가 최대보다 큽니다.");
        put(key, v);
    }

    /**
     * 전체 중지를 켜거나 끕니다. 켜면 사유를 함께 저장하고, 끄면 사유를 비웁니다.
     * 자동으로 끄는 코드는 없습니다(끄는 것은 항상 사용자).
     */
    public void setKillSwitch(boolean active, String reason) {
        put(KILL_SWITCH, String.valueOf(active));
        put(KILL_SWITCH_REASON, active && reason != null ? reason.trim() : "");
    }

    /**
     * 해당 연도의 평일 휴장일 목록(holidayDate, description).
     * 날짜는 LocalDate로 바꿔 "YYYY-MM-DD"로 응답합니다(java.sql.Date를 그대로 두면 UTC 시각 문자열로 바뀌어 하루 어긋나 보임).
     */
    public List<Map<String, Object>> holidays(int year) {
        return jdbc.query("SELECT holiday_date, description FROM aim_market_holiday WHERE market_code='KR' AND YEAR(holiday_date)=? ORDER BY holiday_date",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("holidayDate", rs.getDate(1).toLocalDate());
                    m.put("description", rs.getString(2));
                    return m;
                }, year);
    }

    /** 휴장일을 추가합니다. 이미 있으면 설명만 바꿉니다. */
    public void addHoliday(LocalDate date, String description) {
        jdbc.update("INSERT INTO aim_market_holiday(market_code,holiday_date,description) VALUES('KR',?,?) ON DUPLICATE KEY UPDATE description=VALUES(description)",
                date, description);
    }

    /** 휴장일을 지웁니다. 없는 날짜면 아무 일도 하지 않습니다. */
    public void removeHoliday(LocalDate date) {
        jdbc.update("DELETE FROM aim_market_holiday WHERE market_code='KR' AND holiday_date=?", date);
    }
}
