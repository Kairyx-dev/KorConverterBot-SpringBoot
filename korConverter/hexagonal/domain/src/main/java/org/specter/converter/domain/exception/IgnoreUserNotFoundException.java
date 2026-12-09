package org.specter.converter.domain.exception;

/// 삭제 대상 `(userId, channelId)` 조합이 변환 제외 목록에 존재하지 않을 때 발생하는 도메인 예외.
public final class IgnoreUserNotFoundException extends IgnoreUserException {
    /// 조회되지 않은 사용자·채널 식별자로 예외를 생성한다.
    ///
    /// @param userId    Discord 사용자 Snowflake ID
    /// @param channelId Discord 채널 Snowflake ID
    public IgnoreUserNotFoundException(long userId, long channelId) {
        super("IgnoreUser not found for userId=%d, channelId=%d".formatted(userId, channelId));
    }
}
