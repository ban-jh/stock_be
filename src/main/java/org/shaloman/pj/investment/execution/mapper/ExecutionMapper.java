package org.shaloman.pj.investment.execution.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.investment.execution.domain.ExecutionRecord;

/**
 * 실행 이력({@code aim_execution}) SQL 접근. SQL은 resources/mapper/execution/ExecutionMapper.xml.
 * 실행 한 번 = 한 행이며, 시작할 때 RUNNING으로 넣고 끝날 때 결과로 바꿉니다.
 */
@Mapper
public interface ExecutionMapper {
    /** 최근 실행부터 limit개. */
    List<ExecutionRecord> findRecent(@Param("limit") int limit);

    /** 실행 하나. 없으면 null. */
    ExecutionRecord findById(@Param("executionId") String executionId);

    /**
     * 실행을 RUNNING으로 등록합니다. idempotency_key가 UNIQUE라 같은 키로 두 번 넣으면 DuplicateKeyException.
     *
     * @param trigger SCHEDULED(매일 일정) 또는 MANUAL(화면 버튼)
     */
    int insert(@Param("executionId") String executionId, @Param("key") String key, @Param("trigger") String trigger);

    /** 멱등 키로 실행 찾기(같은 요청의 처음 결과를 돌려주기 위해). */
    ExecutionRecord findByKey(@Param("key") String key);

    /**
     * 실행을 끝냅니다.
     *
     * @param status      COMPLETED, STOPPED(검사에 걸려 중단), FAILED(오류)
     * @param stopReason  중단·실패 사유(사람이 읽는 문장)
     * @param summaryJson 검사 결과·날짜별 판단 근거·새 주문 요약 JSON
     */
    int finish(@Param("executionId") String executionId, @Param("status") String status,
               @Param("strategyCode") String strategyCode, @Param("strategyVersion") Integer strategyVersion,
               @Param("stopReason") String stopReason, @Param("summaryJson") String summaryJson);

    /** 서버 재시작 시 RUNNING으로 남은 실행을 모두 FAILED로 정리합니다. 바뀐 행 수를 돌려줍니다. */
    int failUnfinished(@Param("reason") String reason);
}
