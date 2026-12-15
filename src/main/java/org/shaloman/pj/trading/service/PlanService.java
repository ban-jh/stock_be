package org.shaloman.pj.trading.service;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.shaloman.pj.common.exception.ConflictException;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.shaloman.pj.engine.StrategyConfigValidator;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;
import org.shaloman.pj.investment.strategy.mapper.StrategyMapper;
import org.shaloman.pj.risk.MarketCalendar;
import org.shaloman.pj.system.setting.SettingService;
import org.shaloman.pj.trading.domain.InvestmentPlan;
import org.shaloman.pj.trading.domain.PaperState;
import org.shaloman.pj.trading.mapper.TradingMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * 운용 계획(화면 D4 ①). 모드당 진행 중(SCHEDULED/ACTIVE) 계획은 하나이며, PAPER만 만들 수 있습니다.
 * 투자금은 시스템 설정의 최소·최대 한도 안이어야 하고, 한도가 비어 있으면 등록을 거부합니다.
 * <p>
 * 계획을 만들면 같은 트랜잭션에서 PAPER 가상 계좌({@code aim_paper_state}, 현금 = 투자금)도 만듭니다.
 * 실제 판단·체결은 {@link PaperRunService}가 시작일부터 처리합니다.
 */
@Service
public class PlanService {
    /**
     * 계획 만들기 요청.
     *
     * @param idempotencyKey  화면이 만든 중복 방지 키
     * @param mode            PAPER만 허용
     * @param strategyCode    활성화된 PAPER 전략 코드
     * @param strategyVersion 그 전략의 활성 버전
     * @param startDate       시작일(오늘 이후 거래일)
     * @param endDate         종료일(선택)
     * @param investmentAmount 투자금(원, 가상)
     * @param lossLimitRate   손실 한도(선택, 0 초과 1 미만 소수)
     */
    public record CreatePlanRequest(@NotBlank @Size(max = 100) String idempotencyKey, @NotBlank String mode,
                                    @NotBlank String strategyCode, @NotNull @Positive Integer strategyVersion,
                                    @NotNull LocalDate startDate, LocalDate endDate, @NotNull @Positive BigDecimal investmentAmount,
                                    @DecimalMin(value = "0", inclusive = false) @DecimalMax(value = "1", inclusive = false) BigDecimal lossLimitRate) {}

    private final TradingMapper mapper;
    private final StrategyMapper strategies;
    private final MarketCalendar calendar;
    private final SettingService settings;
    private final JsonMapper json;

    public PlanService(TradingMapper mapper, StrategyMapper strategies, MarketCalendar calendar, SettingService settings, JsonMapper json) {
        this.mapper = mapper;
        this.strategies = strategies;
        this.calendar = calendar;
        this.settings = settings;
        this.json = json;
    }

    /** 모든 계획(최근 것부터). */
    public List<InvestmentPlan> list() { return mapper.findPlans(); }

    /**
     * 계획을 만듭니다. 검사 순서: 멱등 키 → 모드 → 전략 버전(활성 PAPER, 설정 검증) → 날짜 → 투자금 한도 → 진행 중 계획 없음.
     *
     * @return 만든 계획. 같은 멱등 키로 이미 만들었으면 그 계획(새로 만들지 않음)
     * @throws IllegalArgumentException 규칙 위반(400)
     * @throws ResourceNotFoundException 전략 버전 없음(404)
     * @throws ConflictException 진행 중 계획이 이미 있음(409)
     */
    @Transactional
    public InvestmentPlan create(CreatePlanRequest r) {
        // 같은 요청이 두 번 와도(네트워크 재전송, 버튼 두 번 클릭) 계획은 하나만
        InvestmentPlan existing = mapper.findPlanByKey(r.idempotencyKey());
        if (existing != null) return existing;
        if (!"PAPER".equals(r.mode())) throw new IllegalArgumentException("LIVE 운용 계획은 10단계(실계좌 주문) 전까지 만들 수 없습니다.");
        StrategyVersion v = strategies.findByCodeAndVersion(r.strategyCode(), r.strategyVersion());
        if (v == null) throw new ResourceNotFoundException("전략 버전을 찾을 수 없습니다.");
        if (!"PAPER".equals(v.getExecutionMode()) || !Boolean.TRUE.equals(v.getEnabled())) throw new IllegalArgumentException("활성화된 PAPER 전략 버전만 고를 수 있습니다.");
        StrategyConfigValidator.parse(json.readTree(v.getConfigJson()));  // 실행할 수 없는 설정이면 지금 거부
        LocalDate today = calendar.today();
        if (r.startDate().isBefore(today)) throw new IllegalArgumentException("시작일은 오늘 이후여야 합니다.");
        if (!calendar.isTradingDay(r.startDate())) throw new IllegalArgumentException("시작일이 휴장일(주말 또는 등록된 휴장일)입니다.");
        if (r.endDate() != null && r.endDate().isBefore(r.startDate())) throw new IllegalArgumentException("종료일이 시작일보다 앞섭니다.");
        BigDecimal min = settings.amount(SettingService.PLAN_MIN), max = settings.amount(SettingService.PLAN_MAX);
        if (min == null || max == null) throw new IllegalArgumentException("투자금 최소·최대 한도가 정해지지 않았습니다. 시스템 관리에서 먼저 정하세요.");
        if (r.investmentAmount().compareTo(min) < 0 || r.investmentAmount().compareTo(max) > 0)
            throw new IllegalArgumentException("투자금은 " + min.toPlainString() + "원 이상 " + max.toPlainString() + "원 이하여야 합니다.");
        // 행 잠금으로 확인(동시에 두 계획을 만드는 경우 대비). 최종 방어선은 active_slot UNIQUE 제약
        if (mapper.lockOpenPlan("PAPER") != null) throw new ConflictException("진행 중인 PAPER 운용 계획이 이미 있습니다. 먼저 중지하세요.");

        InvestmentPlan p = new InvestmentPlan();
        p.idempotencyKey = r.idempotencyKey();
        p.mode = "PAPER";
        p.strategyCode = v.getStrategyCode();
        p.strategyVersion = v.getVersionNo();
        p.startDate = r.startDate();
        p.endDate = r.endDate();
        p.investmentAmount = r.investmentAmount();
        p.lossLimitRate = r.lossLimitRate();
        try {
            mapper.insertPlan(p);
        } catch (DuplicateKeyException e) {
            // 동시 요청 경합: 같은 키면 먼저 저장된 계획을 돌려주고, 아니면 진행 중 계획 충돌
            InvestmentPlan same = mapper.findPlanByKey(r.idempotencyKey());
            if (same != null) return same;
            throw new ConflictException("진행 중인 PAPER 운용 계획이 이미 있습니다.");
        }
        // 가상 계좌: 현금 = 투자금, 아직 처리한 날 없음(dayIndex −1), 대기 주문 없음
        PaperState st = new PaperState();
        st.planId = p.planId;
        st.cash = r.investmentAmount();
        st.dayIndex = -1;
        st.pendingJson = "[]";
        mapper.insertState(st);
        return mapper.findPlan(p.planId);
    }

    /**
     * 진행 중 계획을 사용자가 중지합니다. 보유 종목은 자동으로 팔지 않고 그대로 둡니다(docs/05-user-decisions.md C1).
     * 아직 체결 전인 엔진 주문과 수동 예약은 모두 취소합니다.
     *
     * @throws ConflictException 이미 끝난(STOPPED/ENDED) 계획일 때
     */
    @Transactional
    public InvestmentPlan stop(long planId) {
        InvestmentPlan p = mapper.findPlan(planId);
        if (p == null) throw new ResourceNotFoundException("운용 계획을 찾을 수 없습니다.");
        if (!"SCHEDULED".equals(p.status) && !"ACTIVE".equals(p.status)) throw new ConflictException("이미 끝난 운용 계획입니다.");
        mapper.updatePlanStatus(planId, "STOPPED", "사용자 중지");
        mapper.cancelDecidedOrders(planId, "운용 계획 중지");
        mapper.cancelPlanRequests(planId, "운용 계획 중지");
        PaperState st = mapper.findState(planId);
        if (st != null) {
            st.pendingJson = "[]";
            mapper.updateState(st);
        }
        return mapper.findPlan(planId);
    }
}
