package org.shaloman.pj.marketdata.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.shaloman.pj.marketdata.domain.CandleCoverage;
import org.shaloman.pj.marketdata.domain.DailyCandle;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface DailyCandleMapper {
    int upsertAll(@Param("rows") List<DailyCandle> rows);
    LocalDate findLastTradeDate(@Param("marketCode") String marketCode, @Param("symbol") String symbol);
    List<DailyCandle> findRange(@Param("marketCode") String marketCode, @Param("symbol") String symbol,
                                @Param("from") LocalDate from, @Param("to") LocalDate to);
    int deleteSymbol(@Param("marketCode") String marketCode, @Param("symbol") String symbol);
    List<CandleCoverage> coverage();
}
