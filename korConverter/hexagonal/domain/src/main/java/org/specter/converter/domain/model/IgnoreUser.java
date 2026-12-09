package org.specter.converter.domain.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.specter.converter.domain.event.IgnoreUserAddedEvent;
import org.specter.converter.domain.event.IgnoreUserEvent;
import org.specter.converter.domain.event.IgnoreUserRemovedEvent;

/// 특정 Discord 채널에서 영타→한글 자동 변환 대상에서 제외할 사용자를 표현하는 Aggregate Root.
///
/// ## 일관성 경계 (Consistency Boundary)
/// - 하나의 `IgnoreUser` 인스턴스는 단일 `(userId, channelId)` 조합의 변환 제외 등록 상태를 캡슐화하며,
///   **1 TX = 1 Aggregate** 트랜잭션 일관성 경계를 형성한다.
/// - 외부 식별자 참조는 원시 값이 아닌 값 객체([UserId], [ChannelId])로만 보유하며, 다른 Aggregate 객체 참조를 두지 않는다.
///
/// ## 불변식 (Invariants)
/// - `id`, `userId`, `channelId`, `name`, `createdAt`, `updatedAt`은 모두 `null`이 될 수 없으며
///   `private` 생성자에서 `Objects.requireNonNull`로 즉시 검증한다
///   (`IgnoreUser` 자체는 참조 `null` 여부만 검사하며, 공백 `name` 차단은 인바운드 `AddIgnoreUserCommand`에서,
///   영속 ID 및 `version` 무결성은 DB·영속 계층 제약에서 보장한다).
/// - 도메인 내부에서 [java.time.Clock]이나 `Instant.now()`를 호출하지 않고,
///   모든 기준 시각([Instant])은 Application 계층에서 주입받는다.
/// - 낙관적 락 버전(`version`)은 신규 생성 시 `0L`로 시작하고, 영속 계층의 `WHERE version = ?` 갱신·삭제에 사용된다.
///
/// ## 수명주기 계약
/// - **신규 생성**: 반드시 [#create]를 사용한다. DB `BIGSERIAL` 발급 전 미저장 상태 센티널
///   [IgnoreUserId#UNSAVED] (`0L`, `ADR-0001`)과 `version = 0L`으로 초기화하고 [IgnoreUserAddedEvent]를 등록한다.
/// - **영속 복원**: 영속 어댑터가 저장소 레코드에서 Aggregate를 복원할 때는 반드시 [#reconstitute]를 사용한다.
///   복원 경로는 과거 사실 재구성이므로 도메인 이벤트를 등록하지 않는다.
/// - **삭제 표시 및 이벤트 수거**: 삭제 전 [#markForRemoval]으로 [IgnoreUserRemovedEvent]를 등록하며,
///   `SaveIgnoreUserPort` 어댑터가 [#pullDomainEvents]로 이벤트를 수거해 동일 물리 트랜잭션 내에서 동기 발행한다.
public final class IgnoreUser {
    private final IgnoreUserId id;
    private final UserId userId;
    private final ChannelId channelId;
    private final String name;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final long version;
    private final List<IgnoreUserEvent> domainEvents = new ArrayList<>();

    private IgnoreUser(
            IgnoreUserId id,
            UserId userId,
            ChannelId channelId,
            String name,
            Instant createdAt,
            Instant updatedAt,
            long version) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.channelId = Objects.requireNonNull(channelId, "channelId");
        this.name = Objects.requireNonNull(name, "name");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.version = version;
    }

    /// 신규 변환 제외 사용자 Aggregate를 생성하고 [IgnoreUserAddedEvent]를 내부 이벤트 버퍼에 등록한다.
    ///
    /// 영속화 이전 단계이므로 식별자는 `ADR-0001`의 미저장 센티널 [IgnoreUserId#UNSAVED] (`0L`),
    /// 버전은 `0L`으로 초기화된다. 참조 매개변수에 `Objects.requireNonNull`을 적용하며
    /// `name`의 공백 여부는 인바운드 `AddIgnoreUserCommand` 경계에서 검증한다.
    ///
    /// @param userId    제외할 Discord 사용자 식별자
    /// @param channelId 제외가 적용되는 Discord 채널 식별자
    /// @param name      표시용 사용자 이름
    /// @param now       Application 계층에서 주입한 생성 기준 시각(UTC)
    /// @return 미저장 상태의 신규 [IgnoreUser] Aggregate
    public static IgnoreUser create(UserId userId, ChannelId channelId, String name, Instant now) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(channelId, "channelId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(now, "now");
        var user = new IgnoreUser(IgnoreUserId.UNSAVED, userId, channelId, name, now, now, 0L);
        user.registerEvent(
                new IgnoreUserAddedEvent(UUID.randomUUID(), "IGNORE_USER_ADDED", user.id.value(), now, user.version));
        return user;
    }

    /// 영속 저장소에서 조회한 상태로부터 [IgnoreUser] Aggregate를 복원한다.
    ///
    /// 이미 저장된 상태를 재구성하는 경로이므로 도메인 이벤트를 등록하지 않는다.
    /// 참조 매개변수에 `Objects.requireNonNull`을 적용하며, 영속 `id`(비-`UNSAVED`)와 `version`의
    /// 범위 무결성은 저장소 레코드 및 DB 제약에 의존한다.
    ///
    /// @param id        DB `BIGSERIAL`로 발급된 영속 식별자
    /// @param userId    Discord 사용자 식별자
    /// @param channelId Discord 채널 식별자
    /// @param name      표시용 사용자 이름
    /// @param createdAt 최초 생성 시각
    /// @param updatedAt 마지막 수정 시각
    /// @param version   낙관적 락 검증에 사용되는 현재 버전
    /// @return 도메인 이벤트가 비어 있는 복원된 [IgnoreUser] Aggregate
    public static IgnoreUser reconstitute(
            IgnoreUserId id,
            UserId userId,
            ChannelId channelId,
            String name,
            Instant createdAt,
            Instant updatedAt,
            long version) {
        return new IgnoreUser(id, userId, channelId, name, createdAt, updatedAt, version);
    }

    /// Aggregate 삭제 의도를 기록하기 위해 [IgnoreUserRemovedEvent]를 내부 이벤트 버퍼에 등록한다.
    ///
    /// @param now Application 계층에서 주입한 삭제 발생 시각(UTC)
    public void markForRemoval(Instant now) {
        Objects.requireNonNull(now, "now");
        registerEvent(new IgnoreUserRemovedEvent(
                UUID.randomUUID(), "IGNORE_USER_REMOVED", this.id.value(), now, this.version));
    }

    /// 누적된 도메인 이벤트를 불변 스냅샷으로 반환하고 내부 버퍼를 비운다.
    ///
    /// 영속 어댑터(`SaveIgnoreUserPort` 구현체)가 저장·삭제 직후 호출해 동일 물리 트랜잭션 내에서
    /// 이벤트를 발행하며, 중복 발행을 방지하기 위해 호출 즉시 버퍼를 초기화한다.
    ///
    /// @return 등록 순서가 보존된 불변 도메인 이벤트 목록
    public List<IgnoreUserEvent> pullDomainEvents() {
        var events = List.copyOf(domainEvents);
        domainEvents.clear();
        return events;
    }

    private void registerEvent(IgnoreUserEvent event) {
        domainEvents.add(event);
    }

    /// Aggregate 영속 식별자를 반환한다.
    ///
    /// @return [IgnoreUserId] (`UNSAVED` 또는 DB 발급 ID)
    public IgnoreUserId id() {
        return id;
    }

    /// 제외 대상 Discord 사용자 식별자를 반환한다.
    ///
    /// @return [UserId]
    public UserId userId() {
        return userId;
    }

    /// 제외가 적용되는 Discord 채널 식별자를 반환한다.
    ///
    /// @return [ChannelId]
    public ChannelId channelId() {
        return channelId;
    }

    /// 표시용 사용자 이름을 반환한다.
    ///
    /// @return 사용자 표시 이름
    public String name() {
        return name;
    }

    /// 최초 생성 시각(UTC)을 반환한다.
    ///
    /// @return 생성 시각
    public Instant createdAt() {
        return createdAt;
    }

    /// 마지막 수정 시각(UTC)을 반환한다.
    ///
    /// @return 수정 시각
    public Instant updatedAt() {
        return updatedAt;
    }

    /// 낙관적 락 검증에 사용되는 현재 버전을 반환한다.
    ///
    /// @return Aggregate 버전
    public long version() {
        return version;
    }
}
