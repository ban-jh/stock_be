package org.shaloman.pj.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiAccessInterceptorTest {
    private static final String TOKEN = "test-token-not-a-secret";

    private MockHttpServletResponse call(String configured, String method, String authorization) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/strategies");
        if (authorization != null) request.addHeader("Authorization", authorization);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean passed = new ApiAccessInterceptor(configured).preHandle(request, response, new Object());
        if (passed) response.setStatus(200);
        return response;
    }

    @Test
    void 토큰_미설정이면_503으로_막는다() throws Exception {
        assertThat(call("", "GET", "Bearer anything").getStatus()).isEqualTo(503);
        assertThat(call(null, "GET", null).getStatus()).isEqualTo(503);
    }

    @Test
    void 토큰이_없거나_틀리면_401() throws Exception {
        assertThat(call(TOKEN, "GET", null).getStatus()).isEqualTo(401);
        assertThat(call(TOKEN, "GET", "Bearer wrong").getStatus()).isEqualTo(401);
        assertThat(call(TOKEN, "GET", TOKEN).getStatus()).isEqualTo(401); // Bearer 접두사 없음
        assertThat(call(TOKEN, "GET", null).getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    }

    @Test
    void 올바른_Bearer_토큰이면_통과() throws Exception {
        assertThat(call(TOKEN, "POST", "Bearer " + TOKEN).getStatus()).isEqualTo(200);
    }

    @Test
    void CORS_사전요청은_토큰없이_통과() throws Exception {
        assertThat(call(TOKEN, "OPTIONS", null).getStatus()).isEqualTo(200);
    }

    @Test
    void 오류_응답에_토큰값을_포함하지_않는다() throws Exception {
        String body = call(TOKEN, "GET", "Bearer wrong").getContentAsString();
        assertThat(body).contains("API_UNAUTHORIZED").doesNotContain(TOKEN).doesNotContain("wrong");
    }
}
