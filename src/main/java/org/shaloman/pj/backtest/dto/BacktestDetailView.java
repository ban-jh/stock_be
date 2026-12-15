package org.shaloman.pj.backtest.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import java.util.Map;
import org.shaloman.pj.investment.portfolio.dto.EquityPointView;
import org.shaloman.pj.investment.portfolio.dto.TradeView;

/**
 * 백테스트 상세 응답(화면 계약 BacktestDetail). {@code @JsonUnwrapped}로 요약 필드를 같은 높이에 펼쳐 넣습니다.
 *
 * @param run         실행 요약
 * @param equity      거래일별 자산 곡선(KOSPI 비교값 포함)
 * @param trades      모든 가상 체결
 * @param sensitivity 비용 0·기본·2배로 같은 기간을 돌린 결과({costMode, totalReturn, maxDrawdown, tradeCount})
 * @param config      실행 당시 전략 설정 JSON 사본(나중에 전략이 바뀌어도 무엇으로 돌렸는지 알 수 있게)
 * @param dataNotes   데이터 한계 메모(생존 편향, 후보·데이터 종목 수, 사용한 비용 등)
 */
public record BacktestDetailView(@JsonUnwrapped BacktestRunView run, List<EquityPointView> equity, List<TradeView> trades,
                                 List<Map<String, Object>> sensitivity, String config, Map<String, Object> dataNotes) {}
