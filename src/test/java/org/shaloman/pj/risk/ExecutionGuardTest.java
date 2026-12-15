package org.shaloman.pj.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shaloman.pj.ai.domain.AiUsageDaily;
import org.shaloman.pj.ai.service.AiUsageService;
import org.shaloman.pj.system.setting.SettingService;

class ExecutionGuardTest {
    private SettingService settings;
    private AiUsageService ai;

    @BeforeEach
    void setUp() {
        settings = mock(SettingService.class);
        ai = mock(AiUsageService.class);
        when(settings.flag(SettingService.EXECUTION_ENABLED)).thenReturn(true);
        when(ai.findRange(any(), any())).thenReturn(List.of());
    }

    private static AiUsageDaily usage(int calls) {
        AiUsageDaily u = new AiUsageDaily();
        u.setCallCount((long) calls);
        return u;
    }

    @Test
    void passesWhenPaperEnabledAndNoKillSwitch() {
        assertThat(new ExecutionGuard(settings, ai, "PAPER", 0).check().clear()).isTrue();
    }

    @Test
    void blocksEverythingWhenNotPaperMode() {
        GuardResult r = new ExecutionGuard(settings, ai, "LIVE", 0).check();
        assertThat(r.blockAll()).isTrue();
        assertThat(r.reasons()).anyMatch(s -> s.contains("PAPER가 아님"));
    }

    @Test
    void blocksEverythingWhenExecutionDisabled() {
        when(settings.flag(SettingService.EXECUTION_ENABLED)).thenReturn(false);
        assertThat(new ExecutionGuard(settings, ai, "PAPER", 0).check().blockAll()).isTrue();
    }

    @Test
    void killSwitchBlocksAutomaticAndManualWithReason() {
        when(settings.flag(SettingService.KILL_SWITCH)).thenReturn(true);
        when(settings.get(SettingService.KILL_SWITCH_REASON)).thenReturn("점검");
        ExecutionGuard g = new ExecutionGuard(settings, ai, "PAPER", 0);
        assertThat(g.check().blockAll()).isTrue();
        assertThat(g.check().reasons()).contains("전체 중지 켜짐: 점검");
        assertThat(g.checkManualOrder()).contains("전체 중지 켜짐");
    }

    @Test
    void aiLimitExceededStopsNewEntriesOnlyAndBlocksAiCalls() {
        when(ai.findRange(any(), any())).thenReturn(List.of(usage(3), usage(2)));
        ExecutionGuard g = new ExecutionGuard(settings, ai, "PAPER", 5);
        GuardResult r = g.check();
        assertThat(r.blockAll()).isFalse();
        assertThat(r.blockEntries()).isTrue();
        assertThatThrownBy(g::requireAiCallAllowed).hasMessageContaining("한도");
    }

    @Test
    void zeroAiLimitMeansAiOffButRuleStrategyContinues() {
        ExecutionGuard g = new ExecutionGuard(settings, ai, "PAPER", 0);
        assertThat(g.check().blockEntries()).isFalse();
        assertThatThrownBy(g::requireAiCallAllowed).hasMessageContaining("꺼져");
    }
}
