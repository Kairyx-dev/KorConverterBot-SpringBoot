package org.specter.converter.adapter.persistence.port;

import static org.specter.converter.adapter.persistence.generated.Tables.IGNORE_USER;

import java.util.List;
import java.util.Objects;
import org.jooq.DSLContext;
import org.specter.converter.application.dto.result.IgnoreUserResult;
import org.specter.converter.application.port.output.IgnoreUserQueryPort;

/// [IgnoreUserQueryPort]를 구현하는 CQRS Level 1 jOOQ 조회 전담 어댑터.
///
/// ## 설계 계약
/// - **Aggregate 우회 프로젝션**: 읽기 경로에서는 `IgnoreUser` Aggregate를 복원하지 않고
///   jOOQ [DSLContext] 조회 결과를 `boolean` 및 [IgnoreUserResult] DTO로 직접 매핑한다.
/// - **jOOQ 전용 / JPA 금지**: 영속 계층 규약에 따라 jOOQ만 사용하며 비즈니스 상태 변경 로직을 두지 않는다.
public class IgnoreUserQueryAdapter implements IgnoreUserQueryPort {

    private final DSLContext dsl;

    /// jOOQ [DSLContext]를 주입받아 조회 어댑터를 생성한다.
    ///
    /// @param dsl jOOQ SQL 실행 컨텍스트
    public IgnoreUserQueryAdapter(DSLContext dsl) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
    }

    @Override
    public boolean existsByUserIdAndChannelId(long userId, long channelId) {
        return dsl.fetchExists(dsl.selectFrom(IGNORE_USER)
                .where(IGNORE_USER.USER_ID.eq(userId).and(IGNORE_USER.CHANNEL_ID.eq(channelId))));
    }

    @Override
    public List<IgnoreUserResult> findAllByChannelId(long channelId) {
        return dsl.selectFrom(IGNORE_USER)
                .where(IGNORE_USER.CHANNEL_ID.eq(channelId))
                .fetch(r -> new IgnoreUserResult(r.getId(), r.getUserId(), r.getChannelId(), r.getName()));
    }
}
