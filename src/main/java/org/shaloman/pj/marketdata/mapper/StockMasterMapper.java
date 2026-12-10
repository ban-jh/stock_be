package org.shaloman.pj.marketdata.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.marketdata.domain.StatusCount;
import org.shaloman.pj.marketdata.domain.StockMaster;

import java.util.List;

@Mapper
public interface StockMasterMapper {
    int upsertAll(@Param("rows") List<StockMaster> rows);
    int updateTradingSuspended(@Param("symbol") String symbol, @Param("suspended") Boolean suspended);
    /** 일봉 수집 대상: KOSPI·KOSDAQ 상장(ACTIVE) 보통주. */
    List<String> findCandleTargets();
    List<StatusCount> countByStatus();
}
