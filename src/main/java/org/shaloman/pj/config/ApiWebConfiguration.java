package org.shaloman.pj.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * /api 전체에 공통 개인 접근 인증을 적용합니다.
 * 계좌·전략·종목·실행·AI 데이터를 반환하지 않는 상태 확인 경로만 인증 없이 엽니다.
 */
@Configuration
public class ApiWebConfiguration implements WebMvcConfigurer {
    /**
     * 인증 없이 허용하는 경로. 고정된 연결 상태와 개발 로드맵만 반환하며 투자·계좌 데이터는 없습니다.
     * 브라우저의 토큰 처리 방식(7단계)이 정해지기 전까지 화면이 쓰는 읽기 전용 경로입니다.
     */
    static final String[] PUBLIC_PATHS = {"/api/system/health", "/api/dashboard/summary", "/api/system/roadmap"};

    private final ApiAccessInterceptor accessInterceptor;

    public ApiWebConfiguration(ApiAccessInterceptor accessInterceptor) {
        this.accessInterceptor = accessInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(accessInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(PUBLIC_PATHS);
    }

    /** 개발 Vue 서버의 로컬 주소만 허용합니다. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:38080", "http://127.0.0.1:38080")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type")
                .maxAge(600);
    }
}
