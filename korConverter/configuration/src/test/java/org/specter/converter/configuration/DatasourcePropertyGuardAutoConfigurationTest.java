package org.specter.converter.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/// [DatasourcePropertyGuardAutoConfiguration]의 미치환 플레이스홀더 fail-fast 계약을 검증하는 테스트.
class DatasourcePropertyGuardAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DatasourcePropertyGuardAutoConfiguration.class));

    @Test
    @DisplayName("spring.datasource.*에 미치환 플레이스홀더가 남아 있으면 컨텍스트 기동 시점에 fail-fast한다")
    void failsFastOnUnresolvedDatasourcePlaceholder() {
        contextRunner
                .withPropertyValues(
                        "spring.datasource.url=jdbc:postgresql://localhost:5432/korbot",
                        "spring.datasource.username=korbot_user",
                        "spring.datasource.password=${bot.datasource.password}")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("bot.datasource.password");
                });
    }

    @Test
    @DisplayName("spring.datasource.* 플레이스홀더가 모두 치환되면 정상 기동한다")
    void succeedsWhenAllDatasourcePropertiesResolve() {
        contextRunner
                .withPropertyValues(
                        "spring.datasource.url=${bot.datasource.url}",
                        "spring.datasource.username=${bot.datasource.username}",
                        "spring.datasource.password=${bot.datasource.password}",
                        "bot.datasource.url=jdbc:postgresql://localhost:5432/korbot",
                        "bot.datasource.username=korbot_user",
                        "bot.datasource.password=korbot_secret")
                .run(context -> assertThat(context).hasNotFailed());
    }
}
