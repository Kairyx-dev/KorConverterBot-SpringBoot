/// 상태 변경 요청을 전달하는 Command DTO 패키지.
///
/// ## 설계 계약
/// - **원시·JDK 타입 전용**: 인바운드 어댑터가 `:domain` 모듈에 의존하지 않도록 Command DTO 필드에는
///   도메인 값 객체(VO)를 두지 않고 원시 타입 및 JDK 표준 타입만 담는다.
/// - **불변 `record` 및 인바운드 입력 가드**: 모든 Command는 Java `record`로 정의하며,
///   인바운드 UseCase 경계 Command는 null·공백 등 필요한 구조적 입력 가드를
///   콤팩트 생성자에서 즉시 실패([IllegalArgumentException])로 검증한다
///   (인바운드 검증 이후 내부 감사 기록 포트로 전달되는 [RecordMessageLogCommand]는 단순 페이로드 `record`로 유지).
///
/// ## 명명 규약
/// - `{Verb}{Subject}Command` (예: [AddIgnoreUserCommand], [RemoveIgnoreUserCommand])
@NullMarked
package org.specter.converter.application.dto.command;

import org.jspecify.annotations.NullMarked;
