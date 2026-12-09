/// 상태 변경 요청을 전달하는 Command DTO 패키지.
///
/// ## 설계 계약
/// - **원시·JDK 타입 전용**: 인바운드 어댑터가 `:domain` 모듈에 의존하지 않도록 Command DTO 필드에는
///   도메인 값 객체(VO)를 두지 않고 원시 타입 및 JDK 표준 타입만 담는다.
/// - **불변 `record` 및 자체 검증**: 모든 Command는 Java `record`로 정의하며,
///   null·공백 등 구조적 입력 불변식은 콤팩트 생성자에서 즉시 실패([IllegalArgumentException])로 검증한다.
///
/// ## 명명 규약
/// - `{Verb}{Subject}Command` (예: [AddIgnoreUserCommand], [RemoveIgnoreUserCommand])
package org.specter.converter.application.dto.command;
