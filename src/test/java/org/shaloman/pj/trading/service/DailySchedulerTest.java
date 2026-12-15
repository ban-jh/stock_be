package org.shaloman.pj.trading.service;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shaloman.pj.market.toss.config.TossApiProperties;
import org.shaloman.pj.marketdata.domain.CollectionStatus;
import org.shaloman.pj.marketdata.service.MarketDataCollectionService;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;

/**
 * 매일 일정({@link DailyScheduler})의 "토스 장애가 이어지면 자동 실행 중지" 규칙을 확인합니다.
 * 토스 429가 마지막 대기(기본 30분) 뒤에도 이어지거나 인증·IP 오류가 나면 수집이 FAILED로 끝나고,
 * 그 뒤 PAPER 실행 시각에 일정이 전체 중지를 켜야 합니다(끄는 것은 사용자만).
 */
class DailySchedulerTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);   // 화요일(거래일)
    private SettingService settings;
    private MarketDataCollectionService collection;
    private PaperRunService runs;
    private MarketCalendar calendar;
    private DailyScheduler scheduler;

    @BeforeEach
    void setUp() {
        settings = mock(SettingService.class);
        collection = mock(MarketDataCollectionService.class);
        runs = mock(PaperRunService.class);
        calendar = mock(MarketCalendar.class);
        TossApiProperties toss = mock(TossApiProperties.class);
        when(toss.enabled()).thenReturn(true);
        when(settings.flag(SettingService.SCHEDULE_ENABLED)).thenReturn(true);
        when(settings.flag(SettingService.KILL_SWITCH)).thenReturn(false);
        when(calendar.today()).thenReturn(TODAY);
        when(calendar.isTradingDay(TODAY)).thenReturn(true);
        when(calendar.now()).thenReturn(TODAY.atTime(21, 0));
        when(calendar.latestConfirmedTradingDay(any(LocalDateTime.class))).thenReturn(TODAY);
        scheduler = new DailyScheduler(settings, collection, runs, calendar, toss);
    }

    /** 수집 상태 모의 객체(jobId, 상태, 메시지만 사용). when(...) 안에서 만들면 Mockito 설정이 꼬이므로 먼저 변수로 만든 뒤 넘깁니다. */
    private static CollectionStatus status(String jobId, String state, String message) {
        CollectionStatus s = mock(CollectionStatus.class);
        when(s.jobId()).thenReturn(jobId);
        when(s.state()).thenReturn(state);
        when(s.message()).thenReturn(message);
        return s;
    }

    @Test
    void tossFailureDuringTodaysCollectionTurnsKillSwitchOn() {
        CollectionStatus started = status("job-1", "RUNNING", null);
        when(collection.start(any())).thenReturn(started);
        scheduler.collect();   // 20:40 수집 시작

        CollectionStatus failed = status("job-1", "FAILED", "토스 429가 계속되어 중단했습니다");
        when(collection.latest()).thenReturn(failed);
        when(runs.latestIndexDate()).thenReturn(TODAY.minusDays(1));   // 오늘 일봉 없음
        scheduler.runPaper();  // 21:00

        verify(settings).setKillSwitch(eq(true), contains("FAILED"));
        verify(settings).setKillSwitch(eq(true), contains("429"));
    }

    @Test
    void successfulCollectionDoesNotTouchKillSwitchAndRunsPaper() {
        CollectionStatus started = status("job-2", "RUNNING", null);
        when(collection.start(any())).thenReturn(started);
        scheduler.collect();

        CollectionStatus done = status("job-2", "SUCCEEDED", null);
        when(collection.latest()).thenReturn(done);
        when(runs.latestIndexDate()).thenReturn(TODAY);
        scheduler.runPaper();

        verify(settings, never()).setKillSwitch(anyBoolean(), any());
        verify(runs).run("SCHEDULED", "SCHEDULED-PAPER-" + TODAY);
    }

    @Test
    void failureOfAnOlderManualCollectionIsNotTreatedAsTodaysFailure() {
        // 오늘 일정이 시작한 작업이 아니면(사용자가 화면에서 돌린 예전 작업 등) 전체 중지를 켜지 않음
        CollectionStatus manual = status("manual-job", "FAILED", "사용자 작업 실패");
        when(collection.latest()).thenReturn(manual);
        when(runs.latestIndexDate()).thenReturn(TODAY);
        scheduler.runPaper();

        verify(settings, never()).setKillSwitch(anyBoolean(), any());
    }

    @Test
    void scheduleOffDoesNothing() {
        when(settings.flag(SettingService.SCHEDULE_ENABLED)).thenReturn(false);
        scheduler.collect();
        scheduler.runPaper();
        verifyNoInteractions(collection, runs);
    }
}
