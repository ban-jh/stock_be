package org.shaloman.pj.trading.service;

import java.time.LocalDate;
import java.util.EnumSet;
import org.shaloman.pj.market.toss.config.TossApiProperties;
import org.shaloman.pj.marketdata.domain.CollectionStatus;
import org.shaloman.pj.marketdata.domain.CollectionTarget;
import org.shaloman.pj.marketdata.service.MarketDataCollectionService;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매일 일정(설정 schedule.enabled=true일 때만). KST 기준.
 * <ul>
 *   <li>평일 20:40 — 지수·종목 일봉 증분 수집 시작(토스 연동이 켜져 있을 때)</li>
 *   <li>평일 21:00~23:45, 15분마다 — 그날 일봉이 저장됐으면 PAPER 실행. 멱등 키가 거래일이라 하루 한 번만 기록됩니다.
 *       23:45까지 일봉이 없으면 "시세 미수집"으로 중단 기록</li>
 * </ul>
 * 수집이 실패(토스 429 연속·장애)하면 그날 PAPER 판단을 하지 않고 전체 중지를 켭니다(끄는 것은 사용자).
 * <p>
 * 서버(이 PC)가 켜져 있어야 동작합니다. 꺼져 있던 날은 다음 실행(일정 또는 화면 버튼) 때 밀린 거래일을 순서대로 처리합니다.
 * 휴장일·주말에는 아무것도 하지 않습니다.
 */
@Component
public class DailyScheduler {
    private static final Logger log = LoggerFactory.getLogger(DailyScheduler.class);

    private final SettingService settings;
    private final MarketDataCollectionService collection;
    private final PaperRunService runs;
    private final MarketCalendar calendar;
    private final TossApiProperties toss;
    /** 오늘 이 일정이 시작한 수집 작업 ID. 다른(수동) 수집의 실패로 전체 중지를 켜지 않도록 구분합니다. */
    private String collectionJobToday;
    /** collectionJobToday를 시작한 날. */
    private LocalDate collectionDay;

    public DailyScheduler(SettingService settings, MarketDataCollectionService collection, PaperRunService runs,
                          MarketCalendar calendar, TossApiProperties toss) {
        this.settings = settings;
        this.collection = collection;
        this.runs = runs;
        this.calendar = calendar;
        this.toss = toss;
    }

    /**
     * 평일 20:40: 지수·종목 일봉 증분 수집 시작. 일봉 확정(20:30) 뒤라 그날 일봉까지 받습니다.
     * 이미 다른 수집이 돌고 있으면 시작에 실패하고 경고만 남깁니다(그 수집이 끝나면 PAPER 판단이 이어짐).
     */
    @Scheduled(cron = "0 40 20 * * MON-FRI", zone = "Asia/Seoul")
    public void collect() {
        if (!settings.flag(SettingService.SCHEDULE_ENABLED) || !calendar.isTradingDay(calendar.today())) return;
        if (!toss.enabled()) {
            log.warn("매일 일정: 토스 연동이 꺼져 있어 일봉 수집을 건너뜁니다");
            return;
        }
        try {
            CollectionStatus s = collection.start(EnumSet.of(CollectionTarget.INDICES, CollectionTarget.CANDLES));
            collectionJobToday = s.jobId();
            collectionDay = calendar.today();
            log.info("매일 일정: 일봉 수집 시작 jobId={}", s.jobId());
        } catch (RuntimeException e) {
            log.warn("매일 일정: 수집 시작 실패 {}", e.getMessage());
        }
    }

    /**
     * 평일 21:00~23:45, 15분마다: 수집이 끝났고 그날 일봉이 있으면 PAPER 실행.
     * 멱등 키가 "SCHEDULED-PAPER-거래일"이라 여러 번 불려도 그날 실행 기록은 하나만 생깁니다.
     */
    @Scheduled(cron = "0 0/15 21-23 * * MON-FRI", zone = "Asia/Seoul")
    public void runPaper() {
        if (!settings.flag(SettingService.SCHEDULE_ENABLED) || runs.running()) return;
        CollectionStatus latest = collection.latest();
        if (latest != null && "RUNNING".equals(latest.state())) return;  // 수집 중이면 다음 15분에 다시
        boolean todayJob = latest != null && latest.jobId() != null && latest.jobId().equals(collectionJobToday) && calendar.today().equals(collectionDay);
        if (todayJob && ("FAILED".equals(latest.state()) || "STOPPED".equals(latest.state()))) {
            String why = "매일 일정: 일봉 수집 " + latest.state() + (latest.message() == null ? "" : " - " + latest.message());
            // 오늘 일정의 수집이 실패·중지 → 데이터를 믿을 수 없으므로 전체 중지(이후 PAPER 실행은 사유와 함께 STOPPED 기록)
            if (!settings.flag(SettingService.KILL_SWITCH)) {
                settings.setKillSwitch(true, why);
                log.warn("{} → 전체 중지를 켭니다", why);
            }
        }
        LocalDate dataDay = calendar.latestConfirmedTradingDay(calendar.now());
        LocalDate latestCandle = runs.latestIndexDate();
        boolean lastTry = calendar.now().getHour() == 23 && calendar.now().getMinute() >= 45;
        // 일봉이 아직 없으면 기다리고, 마지막 시도(23:45)에만 "시세 미수집"으로 기록합니다.
        if ((latestCandle == null || latestCandle.isBefore(dataDay)) && !lastTry) return;
        try {
            runs.run("SCHEDULED", "SCHEDULED-PAPER-" + dataDay);
        } catch (RuntimeException e) {
            log.warn("매일 일정: PAPER 실행 실패 {}", e.getMessage());
        }
    }

}
