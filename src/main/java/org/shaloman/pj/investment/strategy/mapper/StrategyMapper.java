package org.shaloman.pj.investment.strategy.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.investment.strategy.domain.StrategyVersion;

/** 전략 버전({@code aim_strategy}) SQL 접근. 전략은 수정하지 않고 새 버전으로 추가합니다. */
@Mapper
public interface StrategyMapper {
    /** 모든 전략 버전. */
    List<StrategyVersion> findAll();

    /** 한 전략 코드의 모든 버전. */
    List<StrategyVersion> findByCode(@Param("strategyCode") String code);

    /** 전략 버전 하나. 없으면 null. */
    StrategyVersion findByCodeAndVersion(@Param("strategyCode") String code, @Param("versionNo") int version);

    /** 새 버전 저장(항상 비활성으로). */
    int insert(StrategyVersion strategy);

    /** 같은 전략 코드의 활성 버전을 모두 끕니다. */
    int disableEnabledVersions(@Param("strategyCode") String code);

    /** 버전 하나를 켭니다. 다른 버전이 켜져 있으면 uk_strategy_enabled 제약에 걸리므로 먼저 disable을 부릅니다. */
    int enableVersion(@Param("strategyCode") String code, @Param("versionNo") int version);

    /** 같은 전략 코드의 모든 행을 잠급니다(SELECT … FOR UPDATE). 동시에 두 버전을 켜는 요청을 줄 세우기 위해. */
    List<Long> lockByCode(@Param("strategyCode") String strategyCode);
}
