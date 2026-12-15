package org.shaloman.pj.risk;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.shaloman.pj.ai.service.AiUsageService;
import org.shaloman.pj.system.setting.SettingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 매매 실행 전 검사(docs/00-development-workflow.md 5절 순서).
 * 1) PAPER 모드 확인 2) 실행 사용 설정 3) 전체 중지 4) AI 월간 한도.
 * 장 시간·시세 신선도와 전략·한도 검증은 실행 서비스({@code PaperRunService})가 이어서 합니다.
 * <p>
 * 실행 모드는 설정 파일(stock.execution.mode), 실행 사용·전체 중지는 DB 설정(aim_system_setting)에서 읽습니다.
 * 매번 DB를 다시 읽으므로 화면에서 전체 중지를 켜면 다음 검사부터 바로 반영됩니다.
 */
@Service
public class ExecutionGuard {
    private final SettingService settings;
    private final AiUsageService aiUsage;
    /** 실행 모드. PAPER 외의 값이면 모든 실행을 막습니다(실계좌 주문 경로는 아직 없음). */
    private final String executionMode;
    /** AI 월간 호출 한도. 0이면 AI를 쓰지 않음. */
    private final int aiMonthlyCallLimit;

    public ExecutionGuard(SettingService settings, AiUsageService aiUsage,
                          @Value("${stock.execution.mode:PAPER}") String executionMode,
                          @Value("${stock.ai.monthly-call-limit:0}") int aiMonthlyCallLimit) {
        this.settings = settings;
        this.aiUsage = aiUsage;
        this.executionMode = executionMode;
        this.aiMonthlyCallLimit = aiMonthlyCallLimit;
    }

    /**
     * 자동(매일 일정)·수동(화면 버튼) PAPER 실행 전 검사. 하나라도 걸리면 모든 사유를 모아 돌려줍니다.
     * AI 한도만 걸리면 blockEntries(신규 매수 중지)이고 매도·손절은 계속합니다(보유 위험을 방치하지 않기 위해).
     */
    public GuardResult check() {
        List<String> reasons = new ArrayList<>();
        boolean blockAll = false, blockEntries = false;
        if (!"PAPER".equals(executionMode)) {
            reasons.add("실행 모드가 PAPER가 아님(" + executionMode + "). 실계좌 주문 경로는 없습니다");
            blockAll = true;
        }
        if (!settings.flag(SettingService.EXECUTION_ENABLED)) {
            reasons.add("실행 사용 설정(execution.enabled)이 꺼져 있음");
            blockAll = true;
        }
        if (settings.flag(SettingService.KILL_SWITCH)) {
            String why = settings.get(SettingService.KILL_SWITCH_REASON);
            reasons.add("전체 중지 켜짐" + (why == null || why.isBlank() ? "" : ": " + why));
            blockAll = true;
        }
        String ai = aiLimitReason();
        if (ai != null) {
            reasons.add(ai);
            blockEntries = true;
        }
        return new GuardResult(blockAll, blockEntries, reasons);
    }

    /** 수동 주문 체결 전 검사: 모드와 전체 중지. (실행 사용 설정은 자동 판단용이므로 보지 않음) */
    public List<String> checkManualOrder() {
        List<String> reasons = new ArrayList<>();
        if (!"PAPER".equals(executionMode)) reasons.add("실행 모드가 PAPER가 아님");
        if (settings.flag(SettingService.KILL_SWITCH)) reasons.add("전체 중지 켜짐");
        return reasons;
    }

    /**
     * AI 월간 한도를 넘었으면 사유, 아니면 null. 한도 0은 "AI 사용 안 함"이라 규칙 전략은 계속합니다.
     * AI를 호출하는 코드는 호출 전에 {@link #requireAiCallAllowed()}를 불러야 합니다.
     */
    public String aiLimitReason() {
        if (aiMonthlyCallLimit <= 0) return null;
        long used = aiCallsThisMonth();
        return used >= aiMonthlyCallLimit ? "AI 월간 호출 한도 초과(" + used + "/" + aiMonthlyCallLimit + "): 신규 매수 중지" : null;
    }

    /** AI 공급자 호출 직전 검사. 한도가 0이거나 넘었으면 예외로 막습니다(우회·기본 분석 진행 없음). */
    public void requireAiCallAllowed() {
        if (aiMonthlyCallLimit <= 0) throw new IllegalStateException("AI 사용이 꺼져 있습니다(월간 한도 0).");
        long used = aiCallsThisMonth();
        if (used >= aiMonthlyCallLimit) throw new IllegalStateException("AI 월간 호출 한도를 넘었습니다(" + used + "/" + aiMonthlyCallLimit + ").");
    }

    /** 이번 달(KST 1일~오늘) AI 호출 수 합계. */
    private long aiCallsThisMonth() {
        LocalDate today = LocalDate.now(MarketCalendar.KST);
        return aiUsage.findRange(today.withDayOfMonth(1), today).stream().mapToLong(u -> u.getCallCount() == null ? 0 : u.getCallCount()).sum();
    }
}
