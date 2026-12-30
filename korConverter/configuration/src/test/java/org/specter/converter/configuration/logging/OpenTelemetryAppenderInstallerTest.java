package org.specter.converter.configuration.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mockStatic;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/// [OpenTelemetryAppenderInstaller]의 OpenTelemetry Logback Appender 설치 위임과
/// `@ConditionalOnBean(OpenTelemetry.class)` 조건부 빈 등록을 검증하는 테스트.
class OpenTelemetryAppenderInstallerTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OpenTelemetryAppenderInstaller.class));

    @Test
    @DisplayName("초기화 빈 실행 시 전달된 OpenTelemetry 인스턴스를 OpenTelemetryAppender에 설치한다")
    void installsProvidedOpenTelemetryOnAfterPropertiesSet() throws Exception {
        // given
        var installer = new OpenTelemetryAppenderInstaller();
        var openTelemetry = OpenTelemetry.noop();
        var initializingBean = installer.openTelemetryAppenderInstaller(openTelemetry);

        // when / then
        assertThat(initializingBean).isNotNull();
        try (var mockedAppender = mockStatic(OpenTelemetryAppender.class)) {
            initializingBean.afterPropertiesSet();
            mockedAppender.verify(() -> OpenTelemetryAppender.install(openTelemetry));
        }
    }

    @Test
    @DisplayName("실제 OpenTelemetry.noop() 인스턴스로 초기화 빈을 실행해도 예외 없이 완료된다")
    void executesCleanlyWithRealNoopOpenTelemetry() {
        // given
        var installer = new OpenTelemetryAppenderInstaller();
        var initializingBean = installer.openTelemetryAppenderInstaller(OpenTelemetry.noop());

        // when / then
        assertThatCode(initializingBean::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("OpenTelemetry 빈이 존재하면 openTelemetryAppenderInstaller 빈이 등록된다")
    void registersInstallerBeanWhenOpenTelemetryBeanExists() {
        contextRunner.withBean(OpenTelemetry.class, OpenTelemetry::noop).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean("openTelemetryAppenderInstaller");
        });
    }

    @Test
    @DisplayName("OpenTelemetry 빈이 없으면 openTelemetryAppenderInstaller 빈을 생략하고 컨텍스트가 정상 기동한다")
    void skipsInstallerBeanWhenOpenTelemetryBeanAbsent() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean("openTelemetryAppenderInstaller");
        });
    }

    @Test
    @DisplayName("management.opentelemetry.enabled=false로 SDK가 비활성화되어도 기동이 실패하지 않는다")
    void startsCleanlyWhenOpenTelemetrySdkDisabled() {
        contextRunner
                .withConfiguration(AutoConfigurations.of(OpenTelemetrySdkAutoConfiguration.class))
                .withPropertyValues("management.opentelemetry.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean("disabledOpenTelemetrySdk");
                    assertThat(context).hasBean("openTelemetryAppenderInstaller");
                });
    }
}
