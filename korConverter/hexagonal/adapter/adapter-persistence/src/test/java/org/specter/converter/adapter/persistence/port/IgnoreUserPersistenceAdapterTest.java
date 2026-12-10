package org.specter.converter.adapter.persistence.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.specter.converter.adapter.persistence.generated.Tables.IGNORE_USER;

import java.time.Instant;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.specter.converter.adapter.persistence.AdapterTestBase;
import org.specter.converter.domain.event.IgnoreUserAddedEvent;
import org.specter.converter.domain.event.IgnoreUserEvent;
import org.specter.converter.domain.event.IgnoreUserRemovedEvent;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.IgnoreUser;
import org.specter.converter.domain.model.IgnoreUserId;
import org.specter.converter.domain.model.UserId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/// [IgnoreUserPersistenceAdapter]의 저장·조회·갱신·삭제, 낙관적 락 충돌, 도메인 이벤트 발행 계약을
/// Testcontainers PostgreSQL 통합 경계에서 검증한다.
@SpringBootTest(classes = AdapterTestBase.AdapterTestConfig.class)
@RecordApplicationEvents
class IgnoreUserPersistenceAdapterTest extends AdapterTestBase {

    @Autowired
    DSLContext dsl;

    @Autowired
    IgnoreUserPersistenceAdapter adapter;

    @Autowired
    ApplicationEvents applicationEvents;

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant UPDATED_AT = Instant.parse("2026-01-02T00:00:00Z");
    private static final Instant LATER_AT = Instant.parse("2026-01-03T00:00:00Z");

    @BeforeEach
    void cleanup() {
        dsl.deleteFrom(IGNORE_USER).execute();
    }

    @Test
    @DisplayName("신규 IgnoreUser 저장 후 사용자·채널 식별자로 복원 조회한다")
    void save_and_load() {
        var user = IgnoreUser.create(new UserId(123L), new ChannelId(456L), "test", NOW);
        adapter.save(user);

        var loaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L));
        assertThat(loaded).isPresent();
        assertThat(loaded.get().userId()).isEqualTo(new UserId(123L));
        assertThat(loaded.get().channelId()).isEqualTo(new ChannelId(456L));
        assertThat(loaded.get().name()).isEqualTo("test");
        assertThat(loaded.get().version()).isZero();
    }

    @Test
    @DisplayName("신규 IgnoreUser 저장 시 IgnoreUserAddedEvent를 동기 발행하고 이벤트 버퍼를 비운다")
    void saveNewUserPublishesAddedEvent() {
        var user = IgnoreUser.create(new UserId(123L), new ChannelId(456L), "test", NOW);

        adapter.save(user);

        var addedEvents = applicationEvents.stream(IgnoreUserAddedEvent.class).toList();
        assertThat(addedEvents).hasSize(1);
        assertThat(addedEvents.getFirst().eventType()).isEqualTo("IGNORE_USER_ADDED");
        assertThat(addedEvents.getFirst().aggregateId()).isEqualTo(IgnoreUserId.UNSAVED.value());
        assertThat(addedEvents.getFirst().occurredAt()).isEqualTo(NOW);
        assertThat(addedEvents.getFirst().aggregateVersion()).isZero();
        assertThat(user.pullDomainEvents()).isEmpty();
    }

    @Test
    @DisplayName("기존 IgnoreUser 갱신 시 변경 내용을 영속화하고 버전을 1 증가시키며 불필요한 이벤트를 발행하지 않는다")
    void saveExistingUserUpdatesStateAndIncrementsVersion() {
        var created = IgnoreUser.create(new UserId(123L), new ChannelId(456L), "before", NOW);
        adapter.save(created);
        var loaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();

        var updated = IgnoreUser.reconstitute(
                loaded.id(),
                loaded.userId(),
                loaded.channelId(),
                "after",
                loaded.createdAt(),
                UPDATED_AT,
                loaded.version());

        adapter.save(updated);

        var reloaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();
        assertThat(reloaded.id()).isEqualTo(loaded.id());
        assertThat(reloaded.name()).isEqualTo("after");
        assertThat(reloaded.createdAt()).isEqualTo(NOW);
        assertThat(reloaded.updatedAt()).isEqualTo(UPDATED_AT);
        assertThat(reloaded.version()).isEqualTo(1L);
        assertThat(applicationEvents.stream(IgnoreUserEvent.class).toList())
                .hasSize(1)
                .allSatisfy(event -> assertThat(event).isInstanceOf(IgnoreUserAddedEvent.class));
    }

    @Test
    @DisplayName("기존 IgnoreUser 갱신 시 DB 버전과 불일치하면 OptimisticLockException을 던지고 DB 상태를 유지한다")
    void saveExistingUserThrowsOptimisticLockExceptionOnVersionMismatch() {
        adapter.save(IgnoreUser.create(new UserId(123L), new ChannelId(456L), "initial", NOW));
        var loaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();

        var firstUpdate = IgnoreUser.reconstitute(
                loaded.id(),
                loaded.userId(),
                loaded.channelId(),
                "first-update",
                loaded.createdAt(),
                UPDATED_AT,
                loaded.version());
        adapter.save(firstUpdate);

        var staleUpdate = IgnoreUser.reconstitute(
                loaded.id(),
                loaded.userId(),
                loaded.channelId(),
                "stale-update",
                loaded.createdAt(),
                LATER_AT,
                loaded.version());

        assertThatThrownBy(() -> adapter.save(staleUpdate))
                .isInstanceOf(OptimisticLockException.class)
                .hasMessageContaining("id=" + loaded.id().value())
                .hasMessageContaining("version=" + loaded.version());

        var current = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();
        assertThat(current.name()).isEqualTo("first-update");
        assertThat(current.version()).isEqualTo(1L);
    }

    @Test
    @DisplayName("일치하는 레코드가 없으면 빈 Optional을 반환한다")
    void load_returns_empty_when_not_found() {
        assertThat(adapter.loadByUserIdAndChannelId(new UserId(999L), new ChannelId(999L)))
                .isEmpty();
    }

    @Test
    @DisplayName("기존 IgnoreUser 삭제 시 레코드를 제거한다")
    void delete_removes_record() {
        var user = IgnoreUser.create(new UserId(123L), new ChannelId(456L), "test", NOW);
        adapter.save(user);

        var loaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();
        adapter.delete(loaded);

        assertThat(adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L)))
                .isEmpty();
    }

    @Test
    @DisplayName("삭제 표시된 IgnoreUser 삭제 시 레코드를 제거하고 IgnoreUserRemovedEvent를 동기 발행한다")
    void deleteMarkedUserRemovesRecordAndPublishesRemovedEvent() {
        adapter.save(IgnoreUser.create(new UserId(123L), new ChannelId(456L), "test", NOW));
        var loaded = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();
        loaded.markForRemoval(LATER_AT);

        adapter.delete(loaded);

        assertThat(adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L)))
                .isEmpty();
        var removedEvents =
                applicationEvents.stream(IgnoreUserRemovedEvent.class).toList();
        assertThat(removedEvents).hasSize(1);
        assertThat(removedEvents.getFirst().eventType()).isEqualTo("IGNORE_USER_REMOVED");
        assertThat(removedEvents.getFirst().aggregateId()).isEqualTo(loaded.id().value());
        assertThat(removedEvents.getFirst().occurredAt()).isEqualTo(LATER_AT);
        assertThat(removedEvents.getFirst().aggregateVersion()).isEqualTo(loaded.version());
        assertThat(loaded.pullDomainEvents()).isEmpty();
    }

    @Test
    @DisplayName("IgnoreUser 삭제 시 DB 버전과 불일치하면 OptimisticLockException을 던지고 이벤트를 발행하지 않는다")
    void deleteThrowsOptimisticLockExceptionOnVersionMismatchWithoutPublishingEvents() {
        adapter.save(IgnoreUser.create(new UserId(123L), new ChannelId(456L), "initial", NOW));
        var stale = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();

        var updated = IgnoreUser.reconstitute(
                stale.id(),
                stale.userId(),
                stale.channelId(),
                "updated",
                stale.createdAt(),
                UPDATED_AT,
                stale.version());
        adapter.save(updated);

        stale.markForRemoval(LATER_AT);

        assertThatThrownBy(() -> adapter.delete(stale))
                .isInstanceOf(OptimisticLockException.class)
                .hasMessageContaining("id=" + stale.id().value())
                .hasMessageContaining("version=" + stale.version());

        var current = adapter.loadByUserIdAndChannelId(new UserId(123L), new ChannelId(456L))
                .orElseThrow();
        assertThat(current.version()).isEqualTo(1L);
        assertThat(applicationEvents.stream(IgnoreUserRemovedEvent.class).toList())
                .isEmpty();
    }
}
