package org.specter.converter.configuration.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mockStatic;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// [OpenTelemetryAppenderInstaller]가 반환하는 [org.springframework.beans.factory.InitializingBean]의
/// OpenTelemetry Logback Appender 설치 위임 행위를 검증하는 순수 단위 테스트.
class OpenTelemetryAppenderInstallerTest {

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
}
