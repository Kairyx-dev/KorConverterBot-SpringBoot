package org.specter.converter.configuration;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/// `spring.datasource.{url,username,password}` 플레이스홀더 미치환을 기동 초기에 차단하는 `@AutoConfiguration` 클래스.
///
/// Spring Boot `Binder`는 `@ConfigurationProperties("spring.datasource")` 바인딩 시 미치환 플레이스홀더를
/// 예외 없이 리터럴 문자열(`"${bot.datasource.*}"`)로 바인딩할 수 있다. 이 자동 구성은 `DataSource`와
/// Flyway 빈 초기화 이전(`BeanFactoryPostProcessor` 단계)에 [Environment#getProperty(String)]로
/// 필수 플레이스홀더 치환을 강제해, `BOT_DATASOURCE_*` 누락 시 DB 연결 시도 없이 즉시 실패(fail-fast)하게 만든다.
///
/// `spring.datasource.*`를 직접 지정하는 escape hatch 경로는 플레이스홀더가 이미 치환된 값이므로 그대로 통과한다.
@AutoConfiguration
public class DatasourcePropertyGuardAutoConfiguration {

    /// `DataSource` 빈 생성 전에 필수 데이터소스 프로퍼티의 플레이스홀더 치환을 검증하는 가드를 등록한다.
    ///
    /// @param environment 현재 애플리케이션 [Environment]
    /// @return 필수 데이터소스 프로퍼티 플레이스홀더를 검증하는 [BeanFactoryPostProcessor]
    @Bean
    public static BeanFactoryPostProcessor datasourcePropertyGuard(Environment environment) {
        return beanFactory -> {
            environment.getProperty("spring.datasource.url");
            environment.getProperty("spring.datasource.username");
            environment.getProperty("spring.datasource.password");
        };
    }
}
