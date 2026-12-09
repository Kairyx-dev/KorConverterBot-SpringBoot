package org.specter.converter.application.port.input;

import org.specter.converter.application.dto.command.AddIgnoreUserCommand;
import org.specter.converter.application.dto.result.IgnoreUserResult;

/// 특정 채널의 영타→한글 변환 제외 사용자를 등록하는 Input Port(UseCase).
///
/// 인바운드 어댑터는 영속 포트를 직접 호출하지 않고 반드시 이 인터페이스를 경유하며,
/// 실행 시 `configuration` 모듈이 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 프록시로 감싼다.
public interface AddIgnoreUserUseCase {
    /// 변환 제외 사용자를 신규 등록하고 결과 DTO를 반환한다.
    ///
    /// @param command 등록할 사용자·채널 식별자와 표시 이름을 담은 Command DTO
    /// @return 등록된 변환 제외 사용자 정보 DTO
    IgnoreUserResult execute(AddIgnoreUserCommand command);
}
