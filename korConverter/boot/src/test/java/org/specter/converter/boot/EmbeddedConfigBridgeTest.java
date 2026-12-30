package org.specter.converter.boot;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.specter.converter.configuration.DatasourcePropertyGuardAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsExportAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsProperties;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryEnvironmentVariableEnvironmentPostProcessor;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/// `:boot` 내장 `application.yml`의 `bot.*` 프로퍼티 브리지, 기본값 노출 및 OTLP 조건부 자동 설정 계약을 검증하는 테스트.
class EmbeddedConfigBridgeTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    private final ApplicationContextRunner otlpContextRunner = contextRunner
            .withBean(Clock.class, () -> Clock.SYSTEM)
            .withConfiguration(AutoConfigurations.of(
                    OpenTelemetrySdkAutoConfiguration.class,
                    OtlpMetricsExportAutoConfiguration.class,
                    OtlpTracingAutoConfiguration.class,
                    OtlpLoggingAutoConfiguration.class));

    private final ApplicationContextRunner datasourceContextRunner = contextRunner
            .withPropertyValues("spring.datasource.hikari.initialization-fail-timeout=-1")
            .withConfiguration(AutoConfigurations.of(
                    DatasourcePropertyGuardAutoConfiguration.class,
                    loadClass("org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")));

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("bot.datasource.* 프로퍼티가 spring.datasource.*로 브리지된다")
    void bridgesBotDatasourcePropertiesToSpringDatasource() {
        datasourceContextRunner
                .withPropertyValues(
                        "bot.datasource.url=jdbc:postgresql://localhost:5432/korbot",
                        "bot.datasource.username=korbot_user",
                        "bot.datasource.password=korbot_secret")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("spring.datasource.url"))
                            .isEqualTo("jdbc:postgresql://localhost:5432/korbot");
                    assertThat(env.getProperty("spring.datasource.username")).isEqualTo("korbot_user");
                    assertThat(env.getProperty("spring.datasource.password")).isEqualTo("korbot_secret");
                });
    }

    @Test
    @DisplayName("spring.datasource.* 직접 오버라이드(escape hatch)가 bot.datasource.* 없이도 정상 동작한다")
    void allowsDirectSpringDatasourceEscapeHatch() {
        datasourceContextRunner
                .withPropertyValues(
                        "spring.datasource.url=jdbc:postgresql://localhost:5432/direct",
                        "spring.datasource.username=direct_user",
                        "spring.datasource.password=direct_secret")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("spring.datasource.url"))
                            .isEqualTo("jdbc:postgresql://localhost:5432/direct");
                    assertThat(env.getProperty("spring.datasource.username")).isEqualTo("direct_user");
                    assertThat(env.getProperty("spring.datasource.password")).isEqualTo("direct_secret");
                });
    }

    @Test
    @DisplayName("bot.datasource.* 중 하나라도 누락되면 DataSource 연결 전 컨텍스트 기동 시점에 fail-fast한다")
    void failsFastWhenBotDatasourcePropertiesMissing() {
        datasourceContextRunner
                .withPropertyValues("bot.datasource.username=korbot_user", "bot.datasource.password=korbot_secret")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("bot.datasource.url");
                });

        datasourceContextRunner
                .withPropertyValues(
                        "bot.datasource.url=jdbc:postgresql://localhost:5432/korbot",
                        "bot.datasource.password=korbot_secret")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("bot.datasource.username");
                });

        datasourceContextRunner
                .withPropertyValues(
                        "bot.datasource.url=jdbc:postgresql://localhost:5432/korbot",
                        "bot.datasource.username=korbot_user")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("bot.datasource.password");
                });
    }

    @Test
    @DisplayName("내장 application.yml이 내부 고정값만 유지하고 Actuator 노출에서 prometheus와 중복 Boot 기본값을 제거한다")
    void exposesInternalDefaultsAndOmitsRemovedSettings() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            var env = context.getEnvironment();
            assertThat(env.getProperty("spring.application.name")).isEqualTo("kor-converter-bot");
            assertThat(env.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
            assertThat(env.getProperty("spring.flyway.baseline-version")).isEqualTo("2");
            assertThat(env.getProperty("spring.flyway.baseline-description")).isEqualTo("legacy JPA schema snapshot");
            assertThat(env.getProperty("management.server.port")).isEqualTo("8081");
            assertThat(env.getProperty("management.endpoints.web.exposure.include"))
                    .isEqualTo("health, info, metrics")
                    .doesNotContain("prometheus");
            assertThat(env.getProperty("management.endpoint.health.show-details"))
                    .isEqualTo("when-authorized");

            assertThat(env.getProperty("logging.structured.format.console")).isNull();
            assertThat(env.getProperty("spring.datasource.driver-class-name")).isNull();
            assertThat(env.getProperty("spring.flyway.enabled")).isNull();
            assertThat(env.getProperty("spring.flyway.locations")).isNull();
            assertThat(env.getProperty("server.port")).isNull();
        });
    }

    @Test
    @DisplayName("기본 bot.otlp.enabled=false로 3종 OTLP 익스포터가 비활성화되고 localhost:4318 폴백이 차단된다")
    void disablesAllThreeOtlpExportersByDefault() {
        otlpContextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            var env = context.getEnvironment();
            assertThat(env.getProperty("management.otlp.metrics.export.enabled", Boolean.class))
                    .isFalse();
            assertThat(env.getProperty("management.tracing.export.otlp.enabled", Boolean.class))
                    .isFalse();
            assertThat(env.getProperty("management.logging.export.otlp.enabled", Boolean.class))
                    .isFalse();

            assertThat(context).hasSingleBean(OpenTelemetry.class);
            assertThat(context).doesNotHaveBean(MeterRegistry.class);
            assertThat(context).doesNotHaveBean(SpanExporter.class);
            assertThat(context).doesNotHaveBean(LogRecordExporter.class);
        });
    }

    @Test
    @DisplayName("OpenObserve OTLP/HTTP Protobuf·gzip·헤더·샘플링 브리지와 기본값이 정상 바인딩된다")
    void bridgesOpenObserveOtlpAndTracingProperties() {
        otlpContextRunner
                .withPropertyValues(
                        "bot.otlp.enabled=true",
                        "bot.otlp.endpoint=http://openobserve:5080/api/default",
                        "bot.otlp.auth-header=Basic dXNlcjpwYXNz")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("management.opentelemetry.otlp.endpoint"))
                            .isEqualTo("http://openobserve:5080/api/default");
                    assertThat(env.getProperty("management.opentelemetry.otlp.compression"))
                            .isEqualTo("gzip");
                    assertThat(env.getProperty("management.opentelemetry.otlp.headers.Authorization"))
                            .isEqualTo("Basic dXNlcjpwYXNz");
                    assertThat(env.getProperty("management.otlp.metrics.export.headers.Authorization"))
                            .isEqualTo("Basic dXNlcjpwYXNz");
                    assertThat(env.getProperty("management.opentelemetry.tracing.export.otlp.headers.stream-name"))
                            .isEqualTo("kor-converter-bot");
                    assertThat(env.getProperty("management.opentelemetry.logging.export.otlp.headers.stream-name"))
                            .isEqualTo("kor-converter-bot");
                    assertThat(env.getProperty("management.otlp.metrics.export.headers.stream-name"))
                            .isNull();
                    assertThat(env.getProperty("management.tracing.sampling.probability"))
                            .isEqualTo("1.0");
                    assertThat(env.getProperty("management.opentelemetry.map-environment-variables", Boolean.class))
                            .isFalse();

                    assertThat(context).hasSingleBean(MeterRegistry.class);
                    assertThat(context).hasSingleBean(SpanExporter.class);
                    assertThat(context).hasSingleBean(LogRecordExporter.class);

                    var metricsProperties = context.getBean(OtlpMetricsProperties.class);
                    assertThat(metricsProperties.getHeaders())
                            .containsEntry("Authorization", "Basic dXNlcjpwYXNz")
                            .doesNotContainKey("stream-name");

                    Class<?> otlpConfigType = Class.forName("io.micrometer.registry.otlp.OtlpConfig");
                    Object otlpConfig = context.getBean(otlpConfigType);
                    @SuppressWarnings("unchecked")
                    var resolvedHeaders = (Map<String, String>)
                            otlpConfigType.getMethod("headers").invoke(otlpConfig);
                    assertThat(resolvedHeaders)
                            .containsEntry("Authorization", "Basic dXNlcjpwYXNz")
                            .doesNotContainKey("stream-name");
                });
    }

    @Test
    @DisplayName("bot.otlp.stream-name과 bot.tracing.sampling-probability 커스텀 값이 브리지에 반영된다")
    void overridesStreamNameAndSamplingProbability() {
        contextRunner
                .withPropertyValues("bot.otlp.stream-name=custom-bot-stream", "bot.tracing.sampling-probability=0.25")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("management.opentelemetry.tracing.export.otlp.headers.stream-name"))
                            .isEqualTo("custom-bot-stream");
                    assertThat(env.getProperty("management.opentelemetry.logging.export.otlp.headers.stream-name"))
                            .isEqualTo("custom-bot-stream");
                    assertThat(env.getProperty("management.tracing.sampling.probability"))
                            .isEqualTo("0.25");
                });
    }

    @Test
    @DisplayName("bot.otlp.enabled=true 상태에서 bot.otlp.endpoint가 누락되면 기동 시점에 fail-fast한다")
    void failsFastWhenOtlpEnabledWithoutEndpoint() {
        otlpContextRunner.withPropertyValues("bot.otlp.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    @DisplayName("management.opentelemetry.map-environment-variables=false로 OTEL_* 환경변수 매핑이 무시된다")
    void ignoresOtelEnvironmentVariablesWhenMappingDisabled() {
        contextRunner
                .withPropertyValues(
                        "bot.otlp.endpoint=http://openobserve:5080/api/default",
                        "OTEL_EXPORTER_OTLP_ENDPOINT=http://rogue-otel:4318")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("management.opentelemetry.map-environment-variables", Boolean.class))
                            .isFalse();

                    var postProcessor =
                            new OpenTelemetryEnvironmentVariableEnvironmentPostProcessor(new DeferredLogs());
                    postProcessor.postProcessEnvironment(env, new SpringApplication());

                    assertThat(env.getPropertySources().contains("openTelemetryEnvironmentVariables"))
                            .isFalse();
                    assertThat(env.getProperty("management.opentelemetry.otlp.endpoint"))
                            .isEqualTo("http://openobserve:5080/api/default");
                });
    }
}
