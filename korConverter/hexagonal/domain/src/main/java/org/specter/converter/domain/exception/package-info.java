/// 도메인 규칙 위반 예외 패키지.
///
/// ## 설계 계약
/// - **Aggregate별 봉인 계층**: 비즈니스 규칙 위반은 Aggregate 단위의 `sealed class`([RuntimeException] 하위)로 모델링하고,
///   구체 실패 사유는 `permits`로 허용된 `final` 서브클래스로 분리해 호출 측의 완전한 `switch` 처리를 지원한다.
/// - **입력 가드와의 구분**: `null`·빈 문자열·범위 오류 등 구조적 입력 오류는 생성자·팩토리·DTO 콤팩트 생성자에서
///   [NullPointerException] (`Objects.requireNonNull`) 또는 [IllegalArgumentException]으로 즉시 실패하며,
///   이 패키지에는 상태·중복·부재 등 도메인 규칙 위반 예외만 둔다.
/// - **외부 의존 금지**: 순수 Java 표준 예외 계층만 사용하며 프레임워크·로깅·Lombok 의존을 금지한다
///   (`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
///
/// ## 명명 규약
/// - 상위 봉인 예외: `{Subject}Exception` (예: [IgnoreUserException])
/// - 구체 예외: `{Subject}{ViolationReason}Exception` (예: [IgnoreUserAlreadyExistsException],
/// [IgnoreUserNotFoundException])
@NullMarked
package org.specter.converter.domain.exception;

import org.jspecify.annotations.NullMarked;
