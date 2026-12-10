package org.shaloman.pj.marketdata.config;

import org.shaloman.pj.marketdata.domain.CollectionTarget;
import org.shaloman.pj.marketdata.service.MarketDataCollectionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * MARKET_DATA_COLLECT_ON_START(예: STOCKS,INDICES,CANDLES)가 설정됐을 때만 서버 기동 직후 수집을 시작합니다.
 * 브라우저 토큰 없이 로컬에서 수집하기 위한 개발용 진입점이며 기본값은 꺼짐(빈 값)입니다.
 */
@Component
@ConditionalOnExpression("'${stock.market-data.collect-on-start:}'.trim().length() > 0")
public class MarketDataCollectOnStartRunner implements ApplicationRunner {
    private final MarketDataCollectionService service;
    private final String targets;

    public MarketDataCollectOnStartRunner(MarketDataCollectionService service,
                                          @Value("${stock.market-data.collect-on-start:}") String targets) {
        this.service = service;
        this.targets = targets;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<CollectionTarget> parsed = EnumSet.noneOf(CollectionTarget.class);
        Arrays.stream(targets.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .forEach(s -> parsed.add(CollectionTarget.valueOf(s.toUpperCase())));
        service.start(parsed);
    }
}
