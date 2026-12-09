package org.specter.converter.adapter.persistence.port;

import static org.specter.converter.adapter.persistence.generated.Tables.IGNORE_USER;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.jooq.DSLContext;
import org.specter.converter.application.port.output.LoadIgnoreUserPort;
import org.specter.converter.application.port.output.SaveIgnoreUserPort;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.IgnoreUser;
import org.specter.converter.domain.model.IgnoreUserId;
import org.specter.converter.domain.model.UserId;
import org.springframework.context.ApplicationEventPublisher;

/// [LoadIgnoreUserPort]와 [SaveIgnoreUserPort]를 구현하는 jOOQ 기반 [IgnoreUser] 영속 어댑터.
///
/// ## 영속성 및 이벤트 발행 계약
/// - **jOOQ 전용 / JPA 금지**: [DSLContext]와 생성된 jOOQ 테이블 메타데이터(`IGNORE_USER`)만 사용하며
///   JPA(`jakarta.persistence.*`)를 사용하지 않는다.
/// - **`reconstitute()` 복원 및 매핑 기준**: [#loadByUserIdAndChannelId]는 조회 레코드를 반드시
///   [IgnoreUser#reconstitute]로 복원해 이벤트를 재발행하지 않는다. 현재처럼 필드 대응이 단순한 경우
///   어댑터 내부에서 직접 변환하고, 매핑이 복잡해지면 전용 매퍼로 분리한다.
/// - **낙관적 락(`WHERE version = ?`)**: 영속된 Aggregate의 갱신([#save])과 삭제([#delete])는
///   `id`와 `version`을 함께 검증하며, 영향 행 수가 `0`이면 [OptimisticLockException]을 던진다.
/// - **동일 물리 트랜잭션 내 동기 이벤트 발행**: 별도 Outbox 테이블 없이 [IgnoreUser#pullDomainEvents]로
///   도메인 이벤트를 수거해 [ApplicationEventPublisher#publishEvent(Object)]로 호출자 UseCase의
///   동일 물리 트랜잭션 안에서 동기 발행한다.
///   - [#save]는 `try/finally` 블록에서 이벤트 버퍼를 비우며 발행하고, [#delete]는 `affected == 0`
///     낙관적 락 검증을 통과한 뒤 이벤트를 발행한다.
/// - **트랜잭션 비개입**: 어댑터 자체에서 트랜잭션을 시작하지 않으며 상위 UseCase 프록시 트랜잭션에 참여한다.
public class IgnoreUserPersistenceAdapter implements LoadIgnoreUserPort, SaveIgnoreUserPort {

    private final DSLContext dsl;
    private final ApplicationEventPublisher eventPublisher;

    /// jOOQ [DSLContext]와 Spring [ApplicationEventPublisher]를 주입받아 영속 어댑터를 생성한다.
    ///
    /// @param dsl            jOOQ SQL 실행 컨텍스트
    /// @param eventPublisher 동일 물리 트랜잭션 내 동기 도메인 이벤트 발행기
    public IgnoreUserPersistenceAdapter(DSLContext dsl, ApplicationEventPublisher eventPublisher) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
    }

    @Override
    public Optional<IgnoreUser> loadByUserIdAndChannelId(UserId userId, ChannelId channelId) {
        return dsl.selectFrom(IGNORE_USER)
                .where(IGNORE_USER.USER_ID.eq(userId.value()).and(IGNORE_USER.CHANNEL_ID.eq(channelId.value())))
                .fetchOptional()
                .map(r -> IgnoreUser.reconstitute(
                        new IgnoreUserId(r.getId()),
                        new UserId(r.getUserId()),
                        new ChannelId(r.getChannelId()),
                        r.getName(),
                        r.getCreatedAt().toInstant(),
                        r.getUpdatedAt().toInstant(),
                        r.getVersion()));
    }

    @Override
    public void save(IgnoreUser ignoreUser) {
        Objects.requireNonNull(ignoreUser, "ignoreUser");
        try {
            if (ignoreUser.id().equals(IgnoreUserId.UNSAVED)) {
                dsl.insertInto(IGNORE_USER)
                        .set(IGNORE_USER.USER_ID, ignoreUser.userId().value())
                        .set(IGNORE_USER.CHANNEL_ID, ignoreUser.channelId().value())
                        .set(IGNORE_USER.NAME, ignoreUser.name())
                        .set(IGNORE_USER.VERSION, ignoreUser.version())
                        .set(IGNORE_USER.CREATED_AT, OffsetDateTime.ofInstant(ignoreUser.createdAt(), ZoneOffset.UTC))
                        .set(IGNORE_USER.UPDATED_AT, OffsetDateTime.ofInstant(ignoreUser.updatedAt(), ZoneOffset.UTC))
                        .execute();
            } else {
                int affected = dsl.update(IGNORE_USER)
                        .set(IGNORE_USER.USER_ID, ignoreUser.userId().value())
                        .set(IGNORE_USER.CHANNEL_ID, ignoreUser.channelId().value())
                        .set(IGNORE_USER.NAME, ignoreUser.name())
                        .set(IGNORE_USER.VERSION, ignoreUser.version() + 1)
                        .set(IGNORE_USER.UPDATED_AT, OffsetDateTime.ofInstant(ignoreUser.updatedAt(), ZoneOffset.UTC))
                        .where(IGNORE_USER
                                .ID
                                .eq(ignoreUser.id().value())
                                .and(IGNORE_USER.VERSION.eq(ignoreUser.version())))
                        .execute();
                if (affected == 0) {
                    throw new OptimisticLockException(
                            "IgnoreUser id=" + ignoreUser.id().value() + " version=" + ignoreUser.version());
                }
            }
        } finally {
            ignoreUser.pullDomainEvents().forEach(eventPublisher::publishEvent);
        }
    }

    @Override
    public void delete(IgnoreUser ignoreUser) {
        Objects.requireNonNull(ignoreUser, "ignoreUser");
        int affected = dsl.deleteFrom(IGNORE_USER)
                .where(IGNORE_USER.ID.eq(ignoreUser.id().value()).and(IGNORE_USER.VERSION.eq(ignoreUser.version())))
                .execute();
        if (affected == 0) {
            throw new OptimisticLockException(
                    "IgnoreUser id=" + ignoreUser.id().value() + " version=" + ignoreUser.version());
        }
        ignoreUser.pullDomainEvents().forEach(eventPublisher::publishEvent);
    }
}
