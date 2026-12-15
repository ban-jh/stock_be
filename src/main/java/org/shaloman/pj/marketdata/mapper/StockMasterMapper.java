package org.shaloman.pj.marketdata.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.marketdata.domain.StatusCount;
import org.shaloman.pj.marketdata.domain.StockMaster;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface StockMasterMapper {
    int upsertAll(@Param("rows") List<StockMaster> rows);
    /** 종목 정보 API에만 있는 값(거래정지 여부, 발행주식수)을 저장합니다. 발행주식수가 null이면 기존 값을 유지합니다. */
    int updateDetail(@Param("symbol") String symbol, @Param("suspended") Boolean suspended, @Param("shares") BigDecimal shares);
    /** 일봉 수집 대상: KOSPI·KOSDAQ 상장(ACTIVE) 보통주. */
    List<String> findCandleTargets();
    List<StatusCount> countByStatus();
}
