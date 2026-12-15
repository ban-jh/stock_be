package org.shaloman.pj.trading.service;

import org.shaloman.pj.backtest.service.BacktestService;
import org.shaloman.pj.investment.execution.mapper.ExecutionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 9단계 장애 복구: 서버가 실행 도중 꺼졌다 켜지면 RUNNING으로 남은 실행·백테스트를 FAILED로 정리합니다.
 * PAPER 하루 처리는 한 트랜잭션이라 중간 상태가 남지 않고, 다음 실행이 마지막으로 처리한 날 다음부터 이어 갑니다.
 */
@Component
public class StartupRecovery implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(StartupRecovery.class);
    private final ExecutionMapper executions;
    private final BacktestService backtests;

    public StartupRecovery(ExecutionMapper executions, BacktestService backtests) {
        this.executions = executions;
        this.backtests = backtests;
    }

    /**
     * 서버가 준비된 직후 한 번 실행됩니다. DB가 꺼져 있어도 서버 기동은 막지 않도록 오류를 삼키고 경고만 남깁니다.
     */
    @Override
    public void run(ApplicationArguments args) {
        try {
            int e = executions.failUnfinished("서버 재시작으로 중단됨");
            int b = backtests.failInterrupted();
            if (e + b > 0) log.warn("재시작 복구: 끝나지 않은 실행 {}건, 백테스트 {}건을 FAILED로 정리", e, b);
        } catch (RuntimeException ex) {
            log.warn("재시작 복구 건너뜀(DB 확인 실패): {}", ex.getClass().getSimpleName());
        }
    }
}
