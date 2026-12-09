package org.specter.converter.domain.model;

/// [IgnoreUser] Aggregate의 영속 식별자 값 객체(`ADR-0001`).
///
/// `ADR-0001`의 DB `BIGSERIAL`(`long`) 전략을 따르며, 영속화 이전 상태는 [#UNSAVED] (`0L`) 센티널로 표현한다.
/// 콤팩트 생성자에서 음수(`value < 0`)를 즉시 차단해 값 객체 불변식을 자체 검증한다.
///
/// @param value `0` 이상의 식별자 값(`0L`은 미저장 센티널, 양수는 DB 발급 ID)
public record IgnoreUserId(long value) {
    /// DB `BIGSERIAL` 발급 전 미저장 Aggregate를 나타내는 센티널 식별자(`0L`).
    public static final IgnoreUserId UNSAVED = new IgnoreUserId(0L);

    /// 식별자 값이 음수가 아닌지 검증하는 콤팩트 생성자.
    ///
    /// @throws IllegalArgumentException `value < 0`인 경우
    public IgnoreUserId {
        if (value < 0) {
            throw new IllegalArgumentException("IgnoreUserId must not be negative, got: " + value);
        }
    }
}
