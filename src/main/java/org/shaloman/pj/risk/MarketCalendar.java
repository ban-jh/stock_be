package org.shaloman.pj.risk;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 한국 시장 거래일 판단. 주말과 aim_market_holiday에 등록한 평일 휴장일을 뺍니다.
 * 일봉 확정 시각은 KST 20:30입니다(시간외·NXT 거래가 20:00까지 있어 수집기와 같은 기준).
 * <p>
 * 평일 휴장일(설날·추석·선거일 등)은 사용자가 시스템 관리 화면에서 등록해야 합니다. 등록하지 않으면 그날을 거래일로 보고,
 * 일봉이 없으니 PAPER 실행이 "시세 미수집"으로 멈춥니다(잘못 매매하지 않고 멈추는 쪽으로 실패).
 */
@Service
public class MarketCalendar {
    /** 이 시스템의 모든 시각 기준(한국 시간). */
    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 이 시각 이후에야 그날 일봉을 확정값으로 봅니다. */
    public static final LocalTime DAILY_CLOSE_CONFIRMED = LocalTime.of(20, 30);

    private final JdbcTemplate jdbc;

    public MarketCalendar(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 거래일 여부: 주말이 아니고 등록된 휴장일도 아니면 true. */
    public boolean isTradingDay(LocalDate date) {
        if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM aim_market_holiday WHERE market_code='KR' AND holiday_date=?", Integer.class, date);
        return n == null || n == 0;
    }

    /**
     * now 기준으로 일봉이 확정됐어야 하는 가장 최근 거래일입니다. 시세 신선도 검사의 기준입니다.
     * 예: 화요일 19:00이면 월요일, 화요일 21:00이면 화요일, 월요일 09:00이면 지난 금요일.
     */
    public LocalDate latestConfirmedTradingDay(LocalDateTime now) {
        LocalDate d = now.toLocalTime().isBefore(DAILY_CLOSE_CONFIRMED) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
        Set<LocalDate> holidays = holidays(d.minusDays(30), d);  // 연휴가 길어도 30일 안에서 끝난다고 봄
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY || holidays.contains(d)) d = d.minusDays(1);
        return d;
    }

    /** 지금 KST 시각. 테스트에서 바꿔 끼울 수 있도록 메서드로 둡니다. */
    public LocalDateTime now() { return LocalDateTime.now(KST); }

    /** 오늘 KST 날짜. */
    public LocalDate today() { return LocalDate.now(KST); }

    /** 해당 연도에 등록된 평일 휴장일(날짜순). */
    public List<LocalDate> holidays(int year) {
        return jdbc.queryForList("SELECT holiday_date FROM aim_market_holiday WHERE market_code='KR' AND YEAR(holiday_date)=? ORDER BY holiday_date", LocalDate.class, year);
    }

    /** 기간 안의 등록 휴장일. */
    private Set<LocalDate> holidays(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbc.queryForList("SELECT holiday_date FROM aim_market_holiday WHERE market_code='KR' AND holiday_date BETWEEN ? AND ?", LocalDate.class, from, to));
    }
}
