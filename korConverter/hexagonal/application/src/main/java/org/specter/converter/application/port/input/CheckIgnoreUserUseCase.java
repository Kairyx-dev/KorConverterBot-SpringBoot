package org.specter.converter.application.port.input;

import org.specter.converter.application.dto.query.CheckIgnoreUserQuery;

/// 특정 사용자가 해당 채널의 변환 제외 목록에 등록되어 있는지 조회하는 Input Port(UseCase).
///
/// CQRS Level 1 읽기 경로의 필수 진입점으로, 인바운드 어댑터가 `IgnoreUserQueryPort`를 직접 우회하지 않도록
/// 경계를 유지하며 `configuration` 모듈이 바깥쪽 `Observation` → 안쪽 읽기 전용(`readOnly = true`)
/// `TransactionTemplate` 프록시로 감싼다.
public interface CheckIgnoreUserUseCase {
    /// 지정한 사용자·채널 조합의 변환 제외 등록 여부를 반환한다.
    ///
    /// @param query 조회 대상 사용자·채널 식별자를 담은 Query DTO
    /// @return 변환 제외 목록에 존재하면 `true`, 그렇지 않으면 `false`
    boolean execute(CheckIgnoreUserQuery query);
}
