package org.specter.converter.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.specter.converter.adapter.persistence.port.IgnoreUserPersistenceAdapter;
import org.specter.converter.adapter.persistence.port.IgnoreUserQueryAdapter;
import org.specter.converter.adapter.persistence.port.MessageLogRecordAdapter;
import org.specter.converter.application.dto.command.AddIgnoreUserCommand;
import org.specter.converter.application.dto.command.ConvertMessageCommand;
import org.specter.converter.application.dto.command.RecordMessageLogCommand;
import org.specter.converter.application.dto.command.RemoveIgnoreUserCommand;
import org.specter.converter.application.dto.query.CheckIgnoreUserQuery;
import org.specter.converter.domain.exception.IgnoreUserAlreadyExistsException;
import org.specter.converter.domain.exception.IgnoreUserNotFoundException;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.IgnoreUser;
import org.specter.converter.domain.model.IgnoreUserId;
import org.specter.converter.domain.model.UserId;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/// [ConverterBeanAutoConfiguration]이 조립하는 빈과 UseCase 동적 프록시 경계를 검증하는 순수 단위 테스트.
@ExtendWith(MockitoExtension.class)
class ConverterBeanAutoConfigurationTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-15T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Mock
    private IgnoreUserPersistenceAdapter persistenceAdapter;

    @Mock
    private IgnoreUserQueryAdapter queryAdapter;

    @Mock
    private MessageLogRecordAdapter messageLogAdapter;

    private ConverterBeanAutoConfiguration sut;
    private List<String> events;
    private RecordingTransactionSpy txSpy;
    private ObservationRegistry observationRegistry;

    @BeforeEach
    void setUp() {
        sut = new ConverterBeanAutoConfiguration();
        events = new ArrayList<>();
        txSpy = new RecordingTransactionSpy(events);
        observationRegistry = ObservationRegistry.create();
        observationRegistry.observationConfig().observationHandler(new RecordingObservationSpy(events));
    }

    @Test
    @DisplayName("clock 빈은 UTC 기준 시스템 시계를 반환한다")
    void clockReturnsUtcSystemClock() {
        // when
        var clock = sut.clock();

        // then
        assertThat(clock).isNotNull();
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
        assertThat(clock.instant()).isNotNull();
    }

    @Test
    @DisplayName("conversionDomainService 빈은 영타를 한글로 변환하는 도메인 서비스를 반환한다")
    void conversionDomainServiceReturnsWorkingInstance() {
        // when
        var service = sut.conversionDomainService();

        // then
        assertThat(service).isNotNull();
        assertThat(service.checkAvailableStr("dkssud")).isTrue();
        assertThat(service.engToKor("dkssud")).isEqualTo("안녕");
    }

    @Test
    @DisplayName("AddIgnoreUserUseCase 프록시는 바깥쪽 Observation과 안쪽 쓰기 트랜잭션으로 위임 실행한다")
    void addIgnoreUserUseCaseWrapsWithObservationOutsideReadWriteTransaction() {
        // given
        var useCase = sut.addIgnoreUserUseCase(persistenceAdapter, FIXED_CLOCK, txSpy, observationRegistry);
        given(persistenceAdapter.loadByUserIdAndChannelId(new UserId(100L), new ChannelId(200L)))
                .willAnswer(invocation -> {
                    events.add("adapter:load");
                    return Optional.empty();
                });
        willAnswer(invocation -> {
                    events.add("adapter:save");
                    return null;
                })
                .given(persistenceAdapter)
                .save(any(IgnoreUser.class));

        // when
        var result = useCase.execute(new AddIgnoreUserCommand(100L, 200L, "alice"));

        // then
        assertThat(result.userId()).isEqualTo(100L);
        assertThat(result.channelId()).isEqualTo(200L);
        assertThat(result.name()).isEqualTo("alice");
        verify(persistenceAdapter).save(any(IgnoreUser.class));
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.add",
                        "tx:begin:readOnly=false",
                        "adapter:load",
                        "adapter:save",
                        "tx:commit",
                        "obs:stop:converter.ignore-user.add");
    }

    @Test
    @DisplayName("AddIgnoreUserUseCase 프록시는 도메인 예외 발생 시 트랜잭션을 롤백하고 Observation 오류를 기록한 뒤 원본 예외를 전파한다")
    void addIgnoreUserUseCaseRollsBackRecordsErrorAndPropagatesDomainException() {
        // given
        var useCase = sut.addIgnoreUserUseCase(persistenceAdapter, FIXED_CLOCK, txSpy, observationRegistry);
        var existing = IgnoreUser.create(new UserId(100L), new ChannelId(200L), "alice", FIXED_NOW);
        given(persistenceAdapter.loadByUserIdAndChannelId(new UserId(100L), new ChannelId(200L)))
                .willReturn(Optional.of(existing));

        // when / then
        assertThatThrownBy(() -> useCase.execute(new AddIgnoreUserCommand(100L, 200L, "alice")))
                .isInstanceOf(IgnoreUserAlreadyExistsException.class);
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.add",
                        "tx:begin:readOnly=false",
                        "tx:rollback",
                        "obs:error:converter.ignore-user.add:IgnoreUserAlreadyExistsException",
                        "obs:stop:converter.ignore-user.add");
    }

    @Test
    @DisplayName("RemoveIgnoreUserUseCase 프록시는 바깥쪽 Observation과 안쪽 쓰기 트랜잭션으로 위임 실행한다")
    void removeIgnoreUserUseCaseWrapsWithObservationOutsideReadWriteTransaction() {
        // given
        var useCase = sut.removeIgnoreUserUseCase(persistenceAdapter, FIXED_CLOCK, txSpy, observationRegistry);
        var existing = IgnoreUser.reconstitute(
                new IgnoreUserId(1L), new UserId(100L), new ChannelId(200L), "alice", FIXED_NOW, FIXED_NOW, 0L);
        given(persistenceAdapter.loadByUserIdAndChannelId(new UserId(100L), new ChannelId(200L)))
                .willAnswer(invocation -> {
                    events.add("adapter:load");
                    return Optional.of(existing);
                });
        willAnswer(invocation -> {
                    events.add("adapter:delete");
                    return null;
                })
                .given(persistenceAdapter)
                .delete(existing);

        // when
        useCase.execute(new RemoveIgnoreUserCommand(100L, 200L));

        // then
        verify(persistenceAdapter).delete(existing);
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.remove",
                        "tx:begin:readOnly=false",
                        "adapter:load",
                        "adapter:delete",
                        "tx:commit",
                        "obs:stop:converter.ignore-user.remove");
    }

    @Test
    @DisplayName("RemoveIgnoreUserUseCase 프록시는 대상 부재 예외 시 트랜잭션을 롤백하고 Observation 오류를 기록한 뒤 원본 예외를 전파한다")
    void removeIgnoreUserUseCaseRollsBackRecordsErrorAndPropagatesNotFoundException() {
        // given
        var useCase = sut.removeIgnoreUserUseCase(persistenceAdapter, FIXED_CLOCK, txSpy, observationRegistry);
        given(persistenceAdapter.loadByUserIdAndChannelId(new UserId(100L), new ChannelId(200L)))
                .willReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> useCase.execute(new RemoveIgnoreUserCommand(100L, 200L)))
                .isInstanceOf(IgnoreUserNotFoundException.class);
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.remove",
                        "tx:begin:readOnly=false",
                        "tx:rollback",
                        "obs:error:converter.ignore-user.remove:IgnoreUserNotFoundException",
                        "obs:stop:converter.ignore-user.remove");
    }

    @Test
    @DisplayName("ConvertMessageUseCase 프록시는 바깥쪽 Observation과 안쪽 쓰기 트랜잭션으로 메시지 변환 및 로그 기록을 위임한다")
    void convertMessageUseCaseWrapsWithObservationOutsideReadWriteTransaction() {
        // given
        var useCase =
                sut.convertMessageUseCase(sut.conversionDomainService(), messageLogAdapter, txSpy, observationRegistry);
        willAnswer(invocation -> {
                    events.add("adapter:record");
                    return null;
                })
                .given(messageLogAdapter)
                .record(any(RecordMessageLogCommand.class));

        // when
        var result = useCase.execute(new ConvertMessageCommand("dkssud", 1L, 200L, "nick", "user"));

        // then
        assertThat(result.originalMessage()).isEqualTo("dkssud");
        assertThat(result.convertedMessage()).isEqualTo("안녕");
        assertThat(result.converted()).isTrue();
        verify(messageLogAdapter).record(any(RecordMessageLogCommand.class));
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.message.convert",
                        "tx:begin:readOnly=false",
                        "adapter:record",
                        "tx:commit",
                        "obs:stop:converter.message.convert");
    }

    @Test
    @DisplayName("ConvertMessageUseCase 프록시는 기록 어댑터 예외 시 트랜잭션을 롤백하고 Observation 오류를 기록한 뒤 원본 예외를 전파한다")
    void convertMessageUseCaseRollsBackRecordsErrorAndPropagatesAdapterException() {
        // given
        var useCase =
                sut.convertMessageUseCase(sut.conversionDomainService(), messageLogAdapter, txSpy, observationRegistry);
        willThrow(new IllegalStateException("log store failure"))
                .given(messageLogAdapter)
                .record(any(RecordMessageLogCommand.class));

        // when / then
        assertThatThrownBy(() -> useCase.execute(new ConvertMessageCommand("dkssud", 1L, 200L, "nick", "user")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("log store failure");
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.message.convert",
                        "tx:begin:readOnly=false",
                        "tx:rollback",
                        "obs:error:converter.message.convert:IllegalStateException",
                        "obs:stop:converter.message.convert");
    }

    @Test
    @DisplayName("CheckIgnoreUserUseCase 프록시는 바깥쪽 Observation과 안쪽 읽기 전용(readOnly=true) 트랜잭션으로 쿼리 서비스에 위임한다")
    void checkIgnoreUserUseCaseWrapsWithObservationOutsideReadOnlyTransaction() {
        // given
        var useCase = sut.checkIgnoreUserUseCase(queryAdapter, txSpy, observationRegistry);
        given(queryAdapter.existsByUserIdAndChannelId(100L, 200L)).willAnswer(invocation -> {
            events.add("adapter:exists");
            return true;
        });

        // when
        var ignored = useCase.execute(new CheckIgnoreUserQuery(100L, 200L));

        // then
        assertThat(ignored).isTrue();
        verify(queryAdapter).existsByUserIdAndChannelId(100L, 200L);
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.check",
                        "tx:begin:readOnly=true",
                        "adapter:exists",
                        "tx:commit",
                        "obs:stop:converter.ignore-user.check");
    }

    @Test
    @DisplayName("CheckIgnoreUserUseCase 프록시는 조회 예외 시 읽기 전용 트랜잭션을 롤백하고 Observation 오류를 기록한 뒤 원본 예외를 전파한다")
    void checkIgnoreUserUseCaseRollsBackReadOnlyTxRecordsErrorAndPropagatesQueryException() {
        // given
        var useCase = sut.checkIgnoreUserUseCase(queryAdapter, txSpy, observationRegistry);
        given(queryAdapter.existsByUserIdAndChannelId(100L, 200L))
                .willThrow(new IllegalStateException("query failure"));

        // when / then
        assertThatThrownBy(() -> useCase.execute(new CheckIgnoreUserQuery(100L, 200L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("query failure");
        assertThat(events)
                .containsExactly(
                        "obs:start:converter.ignore-user.check",
                        "tx:begin:readOnly=true",
                        "tx:rollback",
                        "obs:error:converter.ignore-user.check:IllegalStateException",
                        "obs:stop:converter.ignore-user.check");
    }

    private static final class RecordingTransactionSpy implements PlatformTransactionManager {

        private final List<String> events;

        private RecordingTransactionSpy(List<String> events) {
            this.events = events;
        }

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            events.add("tx:begin:readOnly=" + definition.isReadOnly());
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            events.add("tx:commit");
        }

        @Override
        public void rollback(TransactionStatus status) {
            events.add("tx:rollback");
        }
    }

    private static final class RecordingObservationSpy implements ObservationHandler<Observation.Context> {

        private final List<String> events;

        private RecordingObservationSpy(List<String> events) {
            this.events = events;
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return true;
        }

        @Override
        public void onStart(Observation.Context context) {
            events.add("obs:start:" + context.getName());
        }

        @Override
        public void onError(Observation.Context context) {
            var error = context.getError();
            var errorType = error != null ? error.getClass().getSimpleName() : "unknown";
            events.add("obs:error:" + context.getName() + ":" + errorType);
        }

        @Override
        public void onStop(Observation.Context context) {
            events.add("obs:stop:" + context.getName());
        }
    }
}
