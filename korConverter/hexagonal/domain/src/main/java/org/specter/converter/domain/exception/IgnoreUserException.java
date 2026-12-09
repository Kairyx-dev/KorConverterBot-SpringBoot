package org.specter.converter.domain.exception;

/// [org.specter.converter.domain.model.IgnoreUser] Aggregate의 비즈니스 규칙 위반을 표현하는 봉인 도메인 예외 계층.
///
/// 허용된 하위 예외([IgnoreUserNotFoundException], [IgnoreUserAlreadyExistsException])는 모두 `final`로 선언해
/// 예외 분기 시 완전한 패턴 매칭을 보장한다.
public sealed class IgnoreUserException extends RuntimeException
        permits IgnoreUserNotFoundException, IgnoreUserAlreadyExistsException {
    /// 구체 하위 예외가 실패 메시지를 전달하기 위한 보호 생성자.
    ///
    /// @param message 도메인 규칙 위반 설명 메시지
    protected IgnoreUserException(String message) {
        super(message);
    }
}
