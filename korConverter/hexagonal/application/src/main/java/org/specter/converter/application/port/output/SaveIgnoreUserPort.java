package org.specter.converter.application.port.output;

import org.specter.converter.domain.model.IgnoreUser;

/// [IgnoreUser] Aggregate의 저장·삭제와 도메인 이벤트 수거·발행을 담당하는 Save Output Port.
///
/// Aggregate 출력 포트 3분할(`Load`·`Save`·`Query`) 중 쓰기 측 영속화를 전담한다.
/// 구현 어댑터는 낙관적 락(`WHERE version = ?`)을 적용하고, [IgnoreUser#pullDomainEvents]로 수거한
/// 도메인 이벤트를 별도 Outbox 없이 **호출자의 동일 물리 트랜잭션 내**에서 동기 발행해야 한다.
public interface SaveIgnoreUserPort {
    /// 신규 또는 변경된 [IgnoreUser] Aggregate를 영속화하고 도메인 이벤트를 발행한다.
    ///
    /// @param ignoreUser 저장할 [IgnoreUser] Aggregate
    void save(IgnoreUser ignoreUser);

    /// 삭제 표시된 [IgnoreUser] Aggregate를 영속 저장소에서 제거하고 도메인 이벤트를 발행한다.
    ///
    /// @param ignoreUser 삭제할 [IgnoreUser] Aggregate
    void delete(IgnoreUser ignoreUser);
}
