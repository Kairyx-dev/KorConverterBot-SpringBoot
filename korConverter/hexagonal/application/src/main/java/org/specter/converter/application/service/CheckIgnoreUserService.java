package org.specter.converter.application.service;

import java.util.Objects;
import org.specter.converter.application.dto.query.CheckIgnoreUserQuery;
import org.specter.converter.application.port.input.CheckIgnoreUserUseCase;
import org.specter.converter.application.port.output.IgnoreUserQueryPort;

/// [CheckIgnoreUserUseCase]를 구현하는 CQRS Level 1 읽기 전용 Application Service.
///
/// Aggregate를 복원하지 않고 [IgnoreUserQueryPort]에 조회를 직접 위임하며,
/// `configuration` 모듈이 바깥쪽 `Observation` → 안쪽 읽기 전용(`readOnly = true`) 트랜잭션 프록시로 감싼다.
/// 프레임워크 어노테이션과 UseCase 간 직접 호출을 금지한다.
public class CheckIgnoreUserService implements CheckIgnoreUserUseCase {

    private final IgnoreUserQueryPort queryPort;

    /// CQRS 조회 출력 포트를 주입받아 서비스를 생성한다.
    ///
    /// @param queryPort 변환 제외 여부 직접 조회 포트
    public CheckIgnoreUserService(IgnoreUserQueryPort queryPort) {
        this.queryPort = Objects.requireNonNull(queryPort, "queryPort");
    }

    @Override
    public boolean execute(CheckIgnoreUserQuery query) {
        Objects.requireNonNull(query, "query");
        return queryPort.existsByUserIdAndChannelId(query.userId(), query.channelId());
    }
}
