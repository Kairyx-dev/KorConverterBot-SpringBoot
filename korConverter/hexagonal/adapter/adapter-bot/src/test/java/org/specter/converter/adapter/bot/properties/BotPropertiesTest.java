package org.specter.converter.adapter.bot.properties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/// [BotProperties]의 `bot.token` 필수 바인딩 및 공백 차단 검증 계약을 확인하는 테스트.
class BotPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(TestConfig.class);

    @Test
    @DisplayName("bot.token이 누락(null)되면 기동 시 바인딩 검증 오류로 차단된다")
    void rejectsMissingToken() {
        contextRunner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    @DisplayName("bot.token이 빈 문자열 또는 공백 문자열이면 기동 시 바인딩 검증 오류로 차단된다")
    void rejectsBlankToken(String blankToken) {
        contextRunner.withPropertyValues("bot.token=" + blankToken).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    @DisplayName("유효한 bot.token이 주어지면 정상 바인딩된다")
    void acceptsValidToken() {
        contextRunner.withPropertyValues("bot.token=valid-discord-token").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(BotProperties.class);
            assertThat(context.getBean(BotProperties.class).token()).isEqualTo("valid-discord-token");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(BotProperties.class)
    static class TestConfig {}
}
