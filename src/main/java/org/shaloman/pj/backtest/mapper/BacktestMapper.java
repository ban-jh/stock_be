package org.shaloman.pj.backtest.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.investment.portfolio.dto.EquityPointView;

/**
 * 백테스트 결과 테이블(aim_backtest_run/trade/equity) 접근. SQL은 resources/mapper/backtest/BacktestMapper.xml.
 */
@Mapper
public interface BacktestMapper {
    /** 실행을 RUNNING 상태로 등록합니다. */
    int insertRun(BacktestRunRow row);
    /** 성공으로 끝냄: 상태 COMPLETED, 지표·데이터 메모 JSON, 종료 시각 저장. */
    int finish(@Param("runId") String runId, @Param("metricsJson") String metricsJson, @Param("dataNotesJson") String dataNotesJson);
    /** 실패로 끝냄(사유 저장). */
    int fail(@Param("runId") String runId, @Param("message") String message);
    /** 서버 재시작 시 RUNNING으로 남은 실행을 모두 FAILED로 정리합니다. 바뀐 행 수를 돌려줍니다. */
    int failAllRunning(@Param("message") String message);
    /** 지금 RUNNING인 실행 수(동시에 하나만 허용하기 위한 확인). */
    int countRunning();
    /** 체결 여러 건 한 번에 저장. 행 Map 키는 XML 참고. */
    int insertTrades(@Param("runId") String runId, @Param("rows") List<Map<String, Object>> rows);
    /** 일별 자산 여러 건 한 번에 저장. */
    int insertEquity(@Param("runId") String runId, @Param("rows") List<Map<String, Object>> rows);
    /** 최근 실행부터 limit개. */
    List<BacktestRunRow> findAll(@Param("limit") int limit);
    /** 실행 하나. 없으면 null. */
    BacktestRunRow findById(@Param("runId") String runId);
    /** 실행의 체결(날짜·순서대로). */
    List<Map<String, Object>> findTrades(@Param("runId") String runId);
    /** 실행의 일별 자산(날짜순). */
    List<EquityPointView> findEquity(@Param("runId") String runId);
}
