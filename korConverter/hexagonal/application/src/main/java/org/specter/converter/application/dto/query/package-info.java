/// CQRS Level 1 읽기 경로 입력을 전달하는 Query DTO 패키지.
///
/// ## 설계 계약
/// - **원시·JDK 타입 전용**: 인바운드 어댑터와 도메인 계층을 격리하기 위해 도메인 값 객체(VO) 없이
///   원시 타입 및 JDK 표준 타입만 담는다.
/// - **불변 `record` 및 입력 가드**: 모든 Query는 Java `record`로 정의하며 필요한 입력 가드가 있는 Query는
///   콤팩트 생성자에서 자체 검증한다(현행 [CheckIgnoreUserQuery]는 콤팩트 생성자 없이 원시 `long` 식별자를
///   그대로 조회 포트로 전달한다).
///
/// ## 명명 규약
/// - `{Verb}{Subject}Query` (예: [CheckIgnoreUserQuery])
@NullMarked
package org.specter.converter.application.dto.query;

import org.jspecify.annotations.NullMarked;
