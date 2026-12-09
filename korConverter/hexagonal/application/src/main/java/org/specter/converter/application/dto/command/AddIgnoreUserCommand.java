package org.specter.converter.application.dto.command;

/// 변환 제외 사용자 등록 요청을 전달하는 Command DTO.
///
/// 인바운드 어댑터를 `:domain`과 격리하기 위해 도메인 값 객체(VO) 없이 원시·JDK 타입만 보유하며,
/// 콤팩트 생성자에서 `name`의 `null`·공백 여부를 즉시 검증한다.
///
/// @param userId    Discord 사용자 Snowflake ID
/// @param channelId Discord 채널 Snowflake ID
/// @param name      표시용 사용자 이름(`null`·공백 불가)
public record AddIgnoreUserCommand(long userId, long channelId, String name) {
    /// `name` 필드의 `null`·공백 여부를 즉시 검증하는 콤팩트 생성자.
    ///
    /// @throws IllegalArgumentException `name`이 `null`이거나 공백 문자열인 경우
    public AddIgnoreUserCommand {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
    }
}
