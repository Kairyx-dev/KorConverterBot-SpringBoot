package org.specter.converter.boot;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.util.FileSize;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.logs.SdkLoggerProvider;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.MarkerFactory;
import org.specter.converter.configuration.logging.OpenTelemetryAppenderInstaller;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.mock.env.MockEnvironment;

/// `:boot` 내장 `logback-spring.xml`의 조건부 앱펜더 제어와 포맷 계약을 검증하는 테스트.
class LogbackConfigurationTest {

    private static final String CONFIG_LOCATION = "classpath:logback-spring.xml";

    private LogbackLoggingSystem loggingSystem;

    @AfterEach
    void tearDown() {
        if (loggingSystem != null) {
            loggingSystem.cleanUp();
        }
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.reset();
    }

    private LoggerContext initializeLogback(MockEnvironment environment) {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.reset();
        context.getStatusManager().clear();

        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(environment), CONFIG_LOCATION, null);
        return context;
    }

    @Test
    @DisplayName("기본값에서는 console 앱펜더만 부착되고 StatusManager 경고·오류가 없으며 log 디렉터리가 생성되지 않는다")
    void defaultsAttachOnlyConsoleWithNoWarningsAndNoLogDir(@TempDir Path tempDir) {
        // given
        Path logDir = tempDir.resolve("log");
        MockEnvironment environment = new MockEnvironment().withProperty("bot.logging.file.dir", logDir.toString());

        // when
        LoggerContext context = initializeLogback(environment);
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        // then
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .filteredOn(status -> status.getLevel() >= Status.WARN)
                .isEmpty();
        assertThat(root.getAppender("console"))
                .withFailMessage(() -> "Expected console appender, statuses="
                        + context.getStatusManager().getCopyOfStatusList())
                .isInstanceOf(ConsoleAppender.class);
        assertThat(root.getAppender("file")).isNull();
        assertThat(root.getAppender("file-warn")).isNull();
        assertThat(root.getAppender("otel")).isNull();
        assertThat(logDir).doesNotExist();
        assertThat(logDir.resolve("kor-bot.log")).doesNotExist();
    }

    @Test
    @DisplayName("file 로깅 활성화 시 롤링 정책 프로퍼티가 바인딩되고 실제 로그 파일에 통일된 포맷으로 기록된다")
    void fileLoggingEnabledBindsRollingPolicyAndWritesFormattedLogs(@TempDir Path tempDir) throws IOException {
        // given
        Path customLogDir = tempDir.resolve("custom-logs");
        MockEnvironment environment = new MockEnvironment()
                .withProperty("bot.logging.file.enabled", "true")
                .withProperty("bot.logging.file.dir", customLogDir.toString())
                .withProperty("bot.logging.file.max-file-size", "25MB")
                .withProperty("bot.logging.file.total-size-cap", "512MB")
                .withProperty("bot.logging.file.max-history", "14");

        // when
        LoggerContext context = initializeLogback(environment);
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        // then
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .filteredOn(status -> status.getLevel() >= Status.WARN)
                .isEmpty();

        var fileAppender = root.getAppender("file");
        assertThat(fileAppender).isInstanceOf(RollingFileAppender.class);
        assertThat(root.getAppender("file-warn")).isNull();

        @SuppressWarnings("unchecked")
        var rollingAppender = (RollingFileAppender<ILoggingEvent>) fileAppender;
        assertThat(rollingAppender.getFile())
                .isEqualTo(customLogDir.resolve("kor-bot.log").toString());
        assertThat(rollingAppender.getEncoder()).isInstanceOf(PatternLayoutEncoder.class);
        var encoder = (PatternLayoutEncoder) rollingAppender.getEncoder();
        assertThat(encoder.getCharset()).isEqualTo(StandardCharsets.UTF_8);
        assertThat(encoder.getPattern()).doesNotContain(":%line").doesNotContain("line)");

        assertThat(rollingAppender.getRollingPolicy()).isInstanceOf(SizeAndTimeBasedRollingPolicy.class);
        var policy = (SizeAndTimeBasedRollingPolicy<?>) rollingAppender.getRollingPolicy();
        assertThat(policy.getFileNamePattern())
                .isEqualTo(customLogDir.resolve("kor-bot.%d{yyyy-MM-dd}.%i.gz").toString());
        assertThat(policy.isCleanHistoryOnStart()).isFalse();
        assertThat(policy.getMaxHistory()).isEqualTo(14);
        assertThat(policy)
                .extracting("maxFileSize", "totalSizeCap")
                .containsExactly(FileSize.valueOf("25MB"), FileSize.valueOf("512MB"));

        // 실제 로그 기록 및 포맷 검증 (스팬 부재 / 스팬 존재 + KVP)
        Logger testLogger = context.getLogger("org.specter.converter.boot.FileTest");
        testLogger.atInfo().addKeyValue("guildId", "999").log("plain message");
        try {
            MDC.put("traceId", "abc123");
            MDC.put("spanId", "def456");
            testLogger.info("traced message");
        } finally {
            MDC.clear();
        }
        rollingAppender.stop();

        Path activeLogFile = customLogDir.resolve("kor-bot.log");
        assertThat(activeLogFile).isRegularFile();
        String content = Files.readString(activeLogFile, StandardCharsets.UTF_8);
        String[] lines = content.strip().split("\\R");
        assertThat(lines).hasSize(2);
        // ISO-8601 타임존 오프셋 포함, 스팬 부재 시 빈 괄호 생략, %kvp{NONE} 적용
        assertThat(lines[0])
                .matches(
                        "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(Z|[+-]\\d{2}:\\d{2}) INFO  --- \\[.*\\] .* : plain message guildId=999$");
        assertThat(lines[0]).doesNotContain("[,]").doesNotContain("[]");
        // 스팬 존재 시 [traceId,spanId] 포함
        assertThat(lines[1]).contains("[abc123,def456]").contains("traced message");
    }

    @Test
    @DisplayName("bot.otlp.enabled=true 시 otel 앱펜더가 부착되고 MDC·KVP·Marker 속성이 OTel LogRecord로 캡처된다")
    void otlpEnabledAttachesOtelAppenderAndCapturesMdcAndKvpAttributes() throws Exception {
        // given
        MockEnvironment environment = new MockEnvironment().withProperty("bot.otlp.enabled", "true");

        // when
        LoggerContext context = initializeLogback(environment);
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        // then
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .filteredOn(status -> status.getLevel() >= Status.WARN)
                .isEmpty();

        var appender = root.getAppender("otel");
        assertThat(appender).isNotNull();
        assertThat(appender.getClass().getName())
                .isEqualTo("io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender");

        List<LogRecordData> captured = new ArrayList<>();
        try (SdkLoggerProvider loggerProvider = SdkLoggerProvider.builder()
                .addLogRecordProcessor((ctx, logRecord) -> captured.add(logRecord.toLogRecordData()))
                .build()) {
            OpenTelemetrySdk openTelemetry =
                    OpenTelemetrySdk.builder().setLoggerProvider(loggerProvider).build();
            new OpenTelemetryAppenderInstaller()
                    .openTelemetryAppenderInstaller(openTelemetry)
                    .afterPropertiesSet();

            Logger testLogger = context.getLogger("org.specter.converter.boot.OtelTest");
            try {
                MDC.put("userId", "42");
                testLogger
                        .atInfo()
                        .addMarker(MarkerFactory.getMarker("AUDIT"))
                        .addKeyValue("latencyMs", 12L)
                        .log("otel structured log");
            } finally {
                MDC.clear();
            }
        }

        assertThat(captured).hasSize(1);
        LogRecordData record = captured.getFirst();
        assertThat(record.getBodyValue().asString()).isEqualTo("otel structured log");
        assertThat(record.getAttributes().get(AttributeKey.stringKey("userId"))).isEqualTo("42");
        assertThat(record.getAttributes().get(AttributeKey.longKey("latencyMs")))
                .isEqualTo(12L);
        assertThat(record.getAttributes().get(AttributeKey.stringArrayKey("logback.marker")))
                .containsExactly("AUDIT");
    }

    @Test
    @DisplayName("bot.logging.console.enabled=false 시 console 앱펜더가 부착되지 않고 경고·오류가 없다")
    void consoleDisabledDoesNotAttachConsoleAppender() {
        // given
        MockEnvironment environment = new MockEnvironment().withProperty("bot.logging.console.enabled", "false");

        // when
        LoggerContext context = initializeLogback(environment);
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

        // then
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .filteredOn(status -> status.getLevel() >= Status.WARN)
                .isEmpty();
        assertThat(root.getAppender("console")).isNull();
        assertThat(root.getAppender("file")).isNull();
        assertThat(root.getAppender("otel")).isNull();
    }
}
