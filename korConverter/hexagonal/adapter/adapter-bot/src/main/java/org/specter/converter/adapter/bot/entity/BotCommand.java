package org.specter.converter.adapter.bot.entity;

import java.util.Arrays;
import lombok.AllArgsConstructor;
import lombok.Getter;

/// Discord 봇에 등록되는 슬래시 명령(`/version`, `/eco`, `/ignore`, `/unignore`) 메타데이터 열거형.
///
/// Discord 명령어 이름과 설명 문자열은 인바운드 어댑터(`adapter-bot`) 내부에만 격리되며,
/// `BotAutoConfiguration`의 JDA 명령 등록과 `CommandListener`의 슬래시 이벤트 분기에 사용된다.
/// Lombok(`@Getter`, `@AllArgsConstructor`)은 `:domain`·`:application`에서는 금지되지만
/// 어댑터 내부 보조 모델에는 허용된다.
@Getter
@AllArgsConstructor
public enum BotCommand {
    /// 봇의 현재 빌드 버전을 조회하는 `/version` 명령.
    ECO_VERSION("version", "봇의 현재 버전이 몇인지 물어봅니다"),
    /// 지정한 문자열을 봇이 그대로 응답하는 테스트용 `/eco` 명령.
    ECO_TEST("eco", "지정한 대사를 봇이 입력하도록 명령합니다. (테스트용)"),
    /// 현재 채널에서 호출 사용자를 변환 제외 대상으로 등록하는 `/ignore` 명령.
    IGNORE_ME("ignore", "봇이 사용자의 대화를 무시하도록 합니다."),
    /// 현재 채널에서 호출 사용자의 변환 제외 설정을 해제하는 `/unignore` 명령.
    UN_IGNORE_ME("unignore", "봇이 사용자의 대화를 다시 들을수 있도록 합니다."),
    /// 등록되지 않은 슬래시 명령 이름에 대응하는 폴백 상수.
    UNKNOWN("unknown", "dump unknown description");

    private final String command;
    private final String description;

    /// Discord 슬래시 명령 이름 문자열에 일치하는 [BotCommand] 상수를 찾는다.
    ///
    /// @param command Discord 이벤트에서 전달된 슬래시 명령 이름
    /// @return 일치하는 명령 상수(없으면 [#UNKNOWN])
    public static BotCommand fromCommand(String command) {
        return Arrays.stream(BotCommand.values())
                .filter(botCommand -> botCommand.getCommand().equals(command))
                .findAny()
                .orElse(BotCommand.UNKNOWN);
    }
}
