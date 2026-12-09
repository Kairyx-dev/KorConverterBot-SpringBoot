package org.specter.converter.configuration;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.lang.reflect.Proxy;
import java.time.Clock;
import org.specter.converter.adapter.persistence.port.IgnoreUserPersistenceAdapter;
import org.specter.converter.adapter.persistence.port.IgnoreUserQueryAdapter;
import org.specter.converter.adapter.persistence.port.MessageLogRecordAdapter;
import org.specter.converter.application.port.input.AddIgnoreUserUseCase;
import org.specter.converter.application.port.input.CheckIgnoreUserUseCase;
import org.specter.converter.application.port.input.ConvertMessageUseCase;
import org.specter.converter.application.port.input.RemoveIgnoreUserUseCase;
import org.specter.converter.application.service.AddIgnoreUserService;
import org.specter.converter.application.service.CheckIgnoreUserService;
import org.specter.converter.application.service.ConvertMessageService;
import org.specter.converter.application.service.RemoveIgnoreUserService;
import org.specter.converter.domain.service.ConversionDomainService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ReflectionUtils;

/// 도메인·애플리케이션·영속 어댑터를 연결하고 UseCase 횡단 관심사를 조립하는 `@AutoConfiguration` 클래스.
///
/// ## 동적 프록시 조립 계약
/// - `:domain`과 `:application`은 프레임워크 어노테이션(`@Service`, `@Transactional`)과 Micrometer에
///   의존하지 않는 순수 Java로 유지되며, 이 클래스가 실행 시점에 JDK 동적 프록시([Proxy])로 경계를 부여한다.
/// - **래핑 순서(바깥쪽 → 안쪽)**: `Observation` 프록시 → `TransactionTemplate` 프록시 → 순수 Application Service.
///   관측 프록시가 트랜잭션 프록시 바깥을 감싸므로 트랜잭션 획득·커밋·롤백 시간까지 UseCase 메트릭과 트레이스에 포함된다.
/// - **트랜잭션 분리 및 일관성 경계**:
///   - Aggregate 변경 쓰기 UseCase([AddIgnoreUserUseCase], [RemoveIgnoreUserUseCase]):
///     기본 쓰기 [TransactionTemplate]으로 감싸 **1 TX = 1 Aggregate** 일관성 경계를 보장한다.
///   - 감사 로그 기록 쓰기 UseCase([ConvertMessageUseCase]):
///     Aggregate 생명주기 밖의 추가 전용(append-only) 감사 로그([org.specter.converter.application.port.output.RecordMessageLogPort])
///     영속화를 위해 기본 쓰기 [TransactionTemplate]으로 감싼다.
///   - 조회 UseCase([CheckIgnoreUserUseCase]): `readOnly = true` [TransactionTemplate]으로 분리한다.
/// - **시계 주입**: 도메인·애플리케이션의 결정적 시각 처리를 위해 `Clock.systemUTC()` 빈을 제공한다.
@AutoConfiguration
public class ConverterBeanAutoConfiguration {

    /// Application 계층이 도메인에 UTC 시각을 주입할 때 사용하는 시스템 시계 빈을 등록한다.
    ///
    /// @return UTC 기준 [Clock]
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /// 무상태 영타→한글 변환 도메인 서비스 빈을 등록한다.
    ///
    /// @return [ConversionDomainService] 인스턴스
    @Bean
    public ConversionDomainService conversionDomainService() {
        return new ConversionDomainService();
    }

    /// [AddIgnoreUserUseCase]를 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 프록시로 조립한다.
    ///
    /// @param adapter   로드·저장 포트 구현 어댑터
    /// @param clock     UTC 기준 시계
    /// @param txManager 스프링 트랜잭션 매니저
    /// @param registry  Micrometer 관측 레지스트리
    /// @return 관측·트랜잭션 프록시로 감싼 [AddIgnoreUserUseCase]
    @Bean
    public AddIgnoreUserUseCase addIgnoreUserUseCase(
            IgnoreUserPersistenceAdapter adapter,
            Clock clock,
            PlatformTransactionManager txManager,
            ObservationRegistry registry) {
        return observed(
                createTxProxy(new AddIgnoreUserService(adapter, adapter, clock), AddIgnoreUserUseCase.class, txManager),
                "converter.ignore-user.add",
                registry);
    }

    /// [RemoveIgnoreUserUseCase]를 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 프록시로 조립한다.
    ///
    /// @param adapter   로드·저장 포트 구현 어댑터
    /// @param clock     UTC 기준 시계
    /// @param txManager 스프링 트랜잭션 매니저
    /// @param registry  Micrometer 관측 레지스트리
    /// @return 관측·트랜잭션 프록시로 감싼 [RemoveIgnoreUserUseCase]
    @Bean
    public RemoveIgnoreUserUseCase removeIgnoreUserUseCase(
            IgnoreUserPersistenceAdapter adapter,
            Clock clock,
            PlatformTransactionManager txManager,
            ObservationRegistry registry) {
        return observed(
                createTxProxy(
                        new RemoveIgnoreUserService(adapter, adapter, clock), RemoveIgnoreUserUseCase.class, txManager),
                "converter.ignore-user.remove",
                registry);
    }

    /// [ConvertMessageUseCase]를 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 프록시로 조립한다.
    ///
    /// @param conversionService 영타→한글 변환 도메인 서비스
    /// @param messageLogAdapter 단방향 감사 로그 기록 어댑터
    /// @param txManager         스프링 트랜잭션 매니저
    /// @param registry          Micrometer 관측 레지스트리
    /// @return 관측·트랜잭션 프록시로 감싼 [ConvertMessageUseCase]
    @Bean
    public ConvertMessageUseCase convertMessageUseCase(
            ConversionDomainService conversionService,
            MessageLogRecordAdapter messageLogAdapter,
            PlatformTransactionManager txManager,
            ObservationRegistry registry) {
        return observed(
                createTxProxy(
                        new ConvertMessageService(conversionService, messageLogAdapter),
                        ConvertMessageUseCase.class,
                        txManager),
                "converter.message.convert",
                registry);
    }

    /// [CheckIgnoreUserUseCase]를 바깥쪽 `Observation` → 안쪽 읽기 전용(`readOnly = true`) 프록시로 조립한다.
    ///
    /// @param queryAdapter CQRS Level 1 조회 어댑터
    /// @param txManager    스프링 트랜잭션 매니저
    /// @param registry     Micrometer 관측 레지스트리
    /// @return 관측·읽기 전용 트랜잭션 프록시로 감싼 [CheckIgnoreUserUseCase]
    @Bean
    public CheckIgnoreUserUseCase checkIgnoreUserUseCase(
            IgnoreUserQueryAdapter queryAdapter, PlatformTransactionManager txManager, ObservationRegistry registry) {
        return observed(
                createReadOnlyTxProxy(
                        new CheckIgnoreUserService(queryAdapter), CheckIgnoreUserUseCase.class, txManager),
                "converter.ignore-user.check",
                registry);
    }

    /// 쓰기 Command UseCase를 기본 [TransactionTemplate]으로 감싸는 JDK 동적 프록시를 생성한다.
    @SuppressWarnings("unchecked")
    private <T> T createTxProxy(T target, Class<T> iface, PlatformTransactionManager txManager) {
        var template = new TransactionTemplate(txManager);
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[] {iface},
                (proxy, method, args) ->
                        template.execute(status -> ReflectionUtils.invokeMethod(method, target, args)));
    }

    /// CQRS Level 1 읽기 Query UseCase를 `readOnly = true` [TransactionTemplate]으로 감싸는 JDK 동적 프록시를 생성한다.
    @SuppressWarnings("unchecked")
    private <T> T createReadOnlyTxProxy(T target, Class<T> iface, PlatformTransactionManager txManager) {
        var template = new TransactionTemplate(txManager);
        template.setReadOnly(true);
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[] {iface},
                (proxy, method, args) ->
                        template.execute(status -> ReflectionUtils.invokeMethod(method, target, args)));
    }

    /// 트랜잭션 프록시 바깥쪽을 Micrometer [Observation]으로 감싸는 최외곽 JDK 동적 프록시를 생성한다.
    ///
    /// 트랜잭션 오버헤드를 포함한 전체 UseCase 실행을 계측하며, Micrometer·[ObservationRegistry] 의존을
    /// `:configuration` 모듈에만 격리해 `:domain`과 `:application`의 프레임워크 비의존성을 유지한다.
    @SuppressWarnings("unchecked")
    private <T> T observed(T target, String name, ObservationRegistry registry) {
        return (T) Proxy.newProxyInstance(
                target.getClass().getClassLoader(),
                target.getClass().getInterfaces(),
                (proxy, method, args) -> Observation.createNotStarted(name, registry)
                        .observe(() -> ReflectionUtils.invokeMethod(method, target, args)));
    }
}
