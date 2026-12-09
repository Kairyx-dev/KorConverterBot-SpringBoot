package org.specter.converter.configuration.logging;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

/// Spring Boot가 관리하는 [OpenTelemetry] 인스턴스를 `runtime/cfg/logback-spring.xml`의
/// [OpenTelemetryAppender]에 연결하는 `@AutoConfiguration` 브리지 클래스.
///
/// ## 설치 필요성 및 실행 시점
/// - Spring Boot 4의 `OpenTelemetryLoggingAutoConfiguration`은 OTLP `LogRecordExporter`를 구성하지만
///   외부 Logback Appender에 SDK를 자동 설치하지 않으므로, 이 브리지 빈이 없으면 Appender가 no-op 상태로
///   동작해 모든 로그 레코드가 유실된다.
/// - `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`로 자동 등록되며,
///   [InitializingBean]이 [OpenTelemetry] 빈 준비 직후 트래픽 처리 전에 1회 설치를 완료해
///   `Logback event → OpenTelemetryAppender → LogRecordExporter → OTLP → Loki` 파이프라인을 연결한다.
@AutoConfiguration
public class OpenTelemetryAppenderInstaller {

    /// [OpenTelemetry] SDK를 [OpenTelemetryAppender]에 설치하는 초기화 빈을 등록한다.
    ///
    /// @param openTelemetry Spring Boot가 관리하는 [OpenTelemetry] 인스턴스
    /// @return 기동 시점에 Appender 설치를 수행하는 [InitializingBean]
    @Bean
    public InitializingBean openTelemetryAppenderInstaller(OpenTelemetry openTelemetry) {
        return () -> OpenTelemetryAppender.install(openTelemetry);
    }
}
