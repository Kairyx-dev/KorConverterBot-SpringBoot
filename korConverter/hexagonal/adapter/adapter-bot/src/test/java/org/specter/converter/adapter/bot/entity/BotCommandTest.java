package org.specter.converter.adapter.bot.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/// [BotCommand] 슬래시 명령 문자열 파싱과 메타데이터 조회를 검증하는 단위 테스트.
class BotCommandTest {

    @ParameterizedTest
    @CsvSource({
        "version, ECO_VERSION",
        "eco, ECO_TEST",
        "ignore, IGNORE_ME",
        "unignore, UN_IGNORE_ME",
        "unknown, UNKNOWN"
    })
    @DisplayName("등록된 슬래시 명령 문자열을 대응하는 BotCommand 상수로 파싱한다")
    void parsesRegisteredCommandStrings(String rawCommand, BotCommand expected) {
        assertThat(BotCommand.fromCommand(rawCommand)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ping", "VERSION", "ignore "})
    @DisplayName("미등록 명령 문자열이나 null·빈 문자열이 전달되면 UNKNOWN 을 반환한다")
    void returnsUnknownForUnregisteredOrNullCommand(String rawCommand) {
        assertThat(BotCommand.fromCommand(rawCommand)).isEqualTo(BotCommand.UNKNOWN);
    }

    @Test
    @DisplayName("각 BotCommand 상수는 명령어 이름과 비어 있지 않은 설명 문자열을 제공한다")
    void exposesCommandNameAndNonBlankDescription() {
        assertThat(BotCommand.ECO_VERSION.getCommand()).isEqualTo("version");
        assertThat(BotCommand.ECO_VERSION.getDescription()).isEqualTo("봇의 현재 버전이 몇인지 물어봅니다");
        assertThat(BotCommand.ECO_TEST.getCommand()).isEqualTo("eco");
        assertThat(BotCommand.IGNORE_ME.getCommand()).isEqualTo("ignore");
        assertThat(BotCommand.UN_IGNORE_ME.getCommand()).isEqualTo("unignore");
        assertThat(BotCommand.UNKNOWN.getCommand()).isEqualTo("unknown");

        for (BotCommand command : BotCommand.values()) {
            assertThat(command.getDescription()).isNotBlank();
        }
    }
}
