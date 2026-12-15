package org.shaloman.pj.backtest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;

/**
 * 백테스트 실행 요청. segment: FULL(기간 전체), TRAIN(앞 70%), TEST(뒤 30% 검증). costMode: ZERO, BASE(전략 설정 그대로), DOUBLE.
 * initialCash를 비우면 1,000만 원으로 시험합니다(가상 시작 금액이며 실제 계좌 금액이 아닙니다).
 */
public record CreateBacktestRequest(@NotBlank String strategyCode, @NotNull @Positive Integer strategyVersion,
                                    @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                                    @NotNull @Pattern(regexp = "FULL|TRAIN|TEST") String segment,
                                    @NotNull @Pattern(regexp = "ZERO|BASE|DOUBLE") String costMode,
                                    @Positive Long initialCash) {}
