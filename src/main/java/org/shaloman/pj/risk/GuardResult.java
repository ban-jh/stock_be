package org.shaloman.pj.risk;

import java.util.List;

/**
 * 실행 전 검사 결과. blockAll이면 아무것도 하지 않고 중단, blockEntries면 신규 매수만 멈추고 매도·손절은 계속합니다.
 * reasons는 실행 이력에 그대로 남깁니다.
 *
 * @param blockAll     true면 실행 전체 중단(PAPER 아님, 실행 사용 꺼짐, 전체 중지)
 * @param blockEntries true면 신규 매수만 중단(AI 한도 초과)
 * @param reasons      막은 이유 문장 목록
 */
public record GuardResult(boolean blockAll, boolean blockEntries, List<String> reasons) {
    /** 아무것도 막지 않았으면 true. */
    public boolean clear() { return !blockAll && !blockEntries; }
}
