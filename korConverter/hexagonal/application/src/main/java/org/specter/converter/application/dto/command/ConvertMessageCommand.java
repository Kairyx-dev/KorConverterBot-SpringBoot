package org.specter.converter.application.dto.command;

/// 영타→한글 메시지 변환을 요청하는 Command DTO.
///
/// 인바운드 어댑터와 도메인 계층을 격리하기 위해 원시·JDK 타입만 보유하며,
/// 콤팩트 생성자에서 `message`가 `null`이면 즉시 [IllegalArgumentException]으로 실패한다.
///
/// @param message       변환 대상 원문 메시지(null 불가)
/// @param guildId       메시지가 수신된 Discord 서버(길드) Snowflake ID
/// @param channelId     메시지가 수신된 Discord 채널 Snowflake ID
/// @param nickName      서버 닉네임(미설정 시 사용자 유효 이름)
/// @param effectiveName Discord 사용자 유효 이름
public record ConvertMessageCommand(
        String message, long guildId, long channelId, String nickName, String effectiveName) {

    /// `message` 필드의 `null` 여부를 즉시 검증하는 콤팩트 생성자.
    ///
    /// @throws IllegalArgumentException `message`가 `null`인 경우
    public ConvertMessageCommand {
        if (message == null) {
            throw new IllegalArgumentException("message must not be null");
        }
    }
}
