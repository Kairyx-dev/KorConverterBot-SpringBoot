package org.specter.converter.application.port.input;

import org.specter.converter.application.dto.command.RemoveIgnoreUserCommand;

/// 특정 채널의 영타→한글 변환 제외 사용자 등록을 해제하는 Input Port(UseCase).
///
/// 인바운드 어댑터의 삭제 요청은 반드시 이 인터페이스를 경유하며,
/// `configuration` 모듈이 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 프록시로 감싸 실행한다.
public interface RemoveIgnoreUserUseCase {
    /// 지정한 사용자·채널의 변환 제외 등록을 삭제한다.
    ///
    /// @param command 삭제할 사용자·채널 식별자를 담은 Command DTO
    void execute(RemoveIgnoreUserCommand command);
}
