package org.shaloman.pj.trading.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 운용 계획({@code aim_investment_plan} 한 행, 화면 계약 InvestmentPlan).
 * "어떤 전략 버전으로, 언제부터 언제까지, 얼마로(가상) 운용할지"를 정합니다. 계획마다 PAPER 가상 계좌가 하나 생깁니다.
 * MyBatis가 값을 채우기 쉽도록 공개 필드로 둡니다.
 */
public class InvestmentPlan {
    /** 계획 ID(DB 자동 번호). */
    public Long planId;
    /** 중복 저장 방지 키. 화면이 만들며, 같은 키로 다시 요청하면 처음 계획을 돌려줍니다. */
    public String idempotencyKey;
    /** PAPER(가상매매). LIVE는 10단계 전까지 거부. */
    public String mode;
    /** 사용할 전략 코드·버전(계획을 만들 때 활성 버전으로 고정). */
    public String strategyCode;
    public Integer strategyVersion;
    /** 시작일(오늘 이후 거래일). 이날부터 판단·체결을 처리합니다. */
    public LocalDate startDate;
    /** 종료일(선택). 이날을 처리한 뒤 ENDED. */
    public LocalDate endDate;
    /** 투자금(원, 가상). 가상 계좌의 시작 현금. */
    public BigDecimal investmentAmount;
    /** 손실 한도(소수, 선택). 0.1이면 총자산이 투자금 대비 −10% 이하가 될 때 계획을 STOPPED로. */
    public BigDecimal lossLimitRate;
    /** SCHEDULED(시작 전), ACTIVE(진행 중), STOPPED(중지), ENDED(종료). */
    public String status;
    /** 중지·종료 사유. */
    public String stopReason;
    /** 진행 중일 때만 mode 값을 갖는 열. UNIQUE 제약으로 모드당 진행 계획을 하나로 제한(화면에는 숨김). */
    @JsonIgnore public String activeSlot;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
