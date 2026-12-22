/// UseCase 및 QueryPort의 실행 결과를 반환하는 Result DTO 패키지.
///
/// ## 설계 계약
/// - **도메인 격리 경계**: 인바운드 어댑터가 `:domain` 모델에 직접 의존하지 않도록 Aggregate·값 객체 대신
///   원시 타입 및 JDK 표준 타입만 담은 불변 `record`로 결과를 반환한다.
/// - **CQRS Level 1 조회 프로젝션**: `QueryPort` 구현체가 Aggregate 복원 없이 저장소 레코드에서
///   이 패키지의 Result DTO로 직접 프로젝션할 수 있다.
///
/// ## 명명 규약
/// - `{Subject}Result` 또는 `{Verb}{Subject}Result` (예: [IgnoreUserResult])
@NullMarked
package org.specter.converter.application.dto.result;

import org.jspecify.annotations.NullMarked;
