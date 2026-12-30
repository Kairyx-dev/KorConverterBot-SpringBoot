package org.specter.converter.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsExportAutoConfiguration;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EmbeddedConfigBridgeTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    @DisplayName("bot.datasource.* 프로퍼티가 spring.datasource.*로 브리지된다")
    void bridgesBotDatasourcePropertiesToSpringDatasource() {
        contextRunner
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
    @DisplayName("bot.datasource.* 미설정 시 기본값 폴백 없이 fail-fast한다")
    void failsFastWhenBotDatasourcePropertiesMissing() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            var env = context.getEnvironment();
            assertThatThrownBy(() -> env.getProperty("spring.datasource.url"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("bot.datasource.url");
            assertThatThrownBy(() -> env.getProperty("spring.datasource.username"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("bot.datasource.username");
            assertThatThrownBy(() -> env.getProperty("spring.datasource.password"))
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
        contextRunner
                .withBean(Clock.class, () -> Clock.SYSTEM)
                .withConfiguration(AutoConfigurations.of(
                        OpenTelemetrySdkAutoConfiguration.class,
                        OtlpMetricsExportAutoConfiguration.class,
                        OtlpTracingAutoConfiguration.class,
                        OtlpLoggingAutoConfiguration.class))
                .run(context -> {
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
                    assertThat(context).doesNotHaveBean("otlpMeterRegistry");
                    assertThat(context).doesNotHaveBean(SpanExporter.class);
                    assertThat(context).doesNotHaveBean(LogRecordExporter.class);
                });
    }
}
