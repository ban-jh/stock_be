package org.shaloman.pj.engine;

import java.util.List;
import java.util.Map;

/**
 * 백테스트 한 번({@link BacktestRunner#run})의 결과입니다. DB 저장과 화면 표시는 {@code backtest} 패키지가 맡습니다.
 *
 * @param equity       거래일마다의 자산(현금·보유 평가액·총자산·비교 지수)
 * @param trades       모든 가상 체결(매수·매도·손절·마지막 날 정리)
 * @param metrics      성과 지표. 키 목록은 {@link Metrics#compute} 참고
 * @param decisionDays 매수·매도를 판단한 날 수(리밸런싱 주기에 따라 정해짐)
 */
public record BacktestResult(List<EquityPoint> equity, List<Trade> trades, Map<String, Object> metrics,
                             int decisionDays) {}
