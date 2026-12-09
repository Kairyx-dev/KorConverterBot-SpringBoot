package org.specter.converter.domain.model;

/// Discord 사용자 Snowflake 식별자 값 객체(`ADR-0001`).
///
/// 원시 `long` 대신 도메인 개념을 명시해 [ChannelId]·[IgnoreUserId]와의 혼동을 방지하며,
/// 콤팩트 생성자에서 양수(`value > 0`) 여부를 자체 검증한다.
///
/// @param value 양수 Discord 사용자 Snowflake ID
public record UserId(long value) {
    /// Discord 사용자 Snowflake ID가 양수인지 검증하는 콤팩트 생성자.
    ///
    /// @throws IllegalArgumentException `value <= 0`인 경우
    public UserId {
        if (value <= 0) {
            throw new IllegalArgumentException("UserId must be positive, got: " + value);
        }
    }
}
