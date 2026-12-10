package org.shaloman.pj.market.toss.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TossApiClientTest {
    @Test
    void extractsOnlySafeReasonCode() {
        // 줄바꿈·탭이 섞인 본문에서도 사유 코드만 꺼냅니다.
        assertThat(TossApiClient.tossReasonCode("{\"error\":{\"referenceId\":\"x\",\"code\":\n\t \"edge-blocked\",\"message\":\"m\"}}"))
                .isEqualTo("edge-blocked");
        assertThat(TossApiClient.tossReasonCode("{\"error\":{\"code\":\"has space\"}}")).isNull();
        assertThat(TossApiClient.tossReasonCode("")).isNull();
        assertThat(TossApiClient.tossReasonCode(null)).isNull();
    }
}
