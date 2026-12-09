package org.specter.converter.domain.exception;

/// 동일한 `(userId, channelId)` 조합이 이미 변환 제외 목록에 등록되어 있을 때 발생하는 도메인 예외.
public final class IgnoreUserAlreadyExistsException extends IgnoreUserException {
    /// 중복 등록된 사용자·채널 식별자로 예외를 생성한다.
    ///
    /// @param userId    Discord 사용자 Snowflake ID
    /// @param channelId Discord 채널 Snowflake ID
    public IgnoreUserAlreadyExistsException(long userId, long channelId) {
        super("IgnoreUser already exists for userId=%d, channelId=%d".formatted(userId, channelId));
    }
}
