package org.specter.converter.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.jspecify.annotations.NullMarked;

/// 헥사고날 아키텍처와 순수 DDD 계층 의존 방향을 컴파일 산출물 수준에서 검증하는 ArchUnit 테스트.
///
/// Gradle 모듈 의존성 선언과 별도로 패키지 간 금지 의존성을 기계적으로 검증해
/// 도메인 순수성, 애플리케이션 프레임워크 비의존성, 인바운드 어댑터의 도메인 격리,
/// 어댑터 간 상호 독립성이 회귀하지 않도록 방어한다.
@AnalyzeClasses(packages = "org.specter.converter", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    /// 도메인 순수성 규칙: `..domain..` 패키지는 Spring(`org.springframework..`) 및 Jakarta(`jakarta..`)에 의존할 수 없다.
    ///
    /// 도메인 모델·이벤트·예외·도메인 서비스가 DI·트랜잭션·JPA 등 프레임워크 API와 결합되면
    /// 단위·속성·뮤테이션 테스트의 독립성과 비즈니스 규칙의 수명이 인프라 기술에 종속되므로 이를 원천 차단한다.
    @ArchTest
    static final ArchRule DOMAIN_MUST_NOT_DEPEND_ON_SPRING = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta..");

    /// 도메인 영속 기술 비의존 규칙: `..domain..` 패키지는 jOOQ(`org.jooq..`)에 의존할 수 없다.
    ///
    /// SQL 빌더와 생성된 테이블 레코드 타입은 아웃바운드 영속 어댑터(`adapter-persistence`)의 내부 구현 세부이므로
    /// 도메인 계층이 DB 스키마 구조에 결합되지 않도록 격리한다.
    @ArchTest
    static final ArchRule DOMAIN_MUST_NOT_DEPEND_ON_JOOQ = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("org.jooq..");

    /// 애플리케이션 프레임워크 비의존 규칙: `..application..` 패키지는 Spring 및 Jakarta API에 의존할 수 없다.
    ///
    /// `@Service`, `@Component`, `@Transactional` 없이 순수 Java 오케스트레이션만 유지하고,
    /// 빈 등록과 `TransactionTemplate`·`Observation` 프록시 경계는 `configuration` 모듈에 일임한다.
    @ArchTest
    static final ArchRule APPLICATION_MUST_NOT_DEPEND_ON_SPRING = noClasses()
            .that()
            .resideInAPackage("..application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta..");

    /// 인바운드 어댑터의 도메인 격리 규칙: `..adapter.bot..` 패키지는 도메인(`model`·`event`·`service`·`exception`)을 직접 참조할 수 없다.
    ///
    /// Discord 인바운드 어댑터는 반드시 `..application.port.input..`의 `*UseCase`와 원시 타입 `record` DTO만
    /// 경유해야 하며, 이를 통해 도메인 내부 모델 변경이 플랫폼 리스너로 전파되는 것을 차단한다.
    @ArchTest
    static final ArchRule ADAPTER_BOT_MUST_NOT_DEPEND_ON_DOMAIN = noClasses()
            .that()
            .resideInAPackage("..adapter.bot..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..domain.model..", "..domain.event..",
                    "..domain.service..", "..domain.exception..");

    /// 어댑터 간 상호 참조 금지(인바운드 → 아웃바운드): `..adapter.bot..` 패키지는 `..adapter.persistence..`에 의존할 수 없다.
    ///
    /// 인바운드 어댑터가 UseCase를 우회해 영속·조회 어댑터를 직접 호출하면 트랜잭션·관측 경계와
    /// 애플리케이션 오케스트레이션이 무력화되므로 헥사고날 포트 경계를 강제한다.
    @ArchTest
    static final ArchRule ADAPTER_BOT_MUST_NOT_DEPEND_ON_PERSISTENCE = noClasses()
            .that()
            .resideInAPackage("..adapter.bot..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..adapter.persistence..");

    /// 어댑터 간 상호 참조 금지(아웃바운드 → 인바운드): `..adapter.persistence..` 패키지는 `..adapter.bot..`에 의존할 수 없다.
    ///
    /// 영속 계층이 Discord 플랫폼 어댑터에 의존하지 않아야 인바운드 채널(예: Discord 외 진입점)과
    /// 아웃바운드 저장소를 서로 독립적으로 교체·테스트할 수 있다.
    @ArchTest
    static final ArchRule ADAPTER_PERSISTENCE_MUST_NOT_DEPEND_ON_BOT = noClasses()
            .that()
            .resideInAPackage("..adapter.persistence..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("..adapter.bot..");

    /// 전 프로덕션 패키지 `@NullMarked` 선언 규칙: jOOQ 생성 패키지(`..generated..`)를 제외한 모든 프로덕션 클래스는
    /// `@NullMarked`가 선언된 패키지에 속해야 한다(`ADR-0005`).
    ///
    /// `NullAway:OnlyNullMarked=true` 모드에서는 신규 패키지에 `package-info.java` 또는 `@NullMarked`가 누락되면
    /// 해당 패키지 전체가 오류 없이 NullAway 검사에서 조용히 제외되므로, 모든 프로덕션 클래스의 소속 패키지를
    /// 검사해 `package-info.java` 미작성 및 `@NullMarked` 누락을 모두 빌드 시점에 차단한다.
    @ArchTest
    static final ArchRule ALL_PRODUCTION_PACKAGES_MUST_BE_NULL_MARKED = classes()
            .that()
            .resideOutsideOfPackage("..generated..")
            .should(new ArchCondition<>("reside in a @NullMarked package") {
                @Override
                public void check(JavaClass item, ConditionEvents events) {
                    if (!item.getPackage().isAnnotatedWith(NullMarked.class)) {
                        String message = String.format(
                                "Package <%s> (containing %s) is missing @NullMarked on package-info.java",
                                item.getPackageName(), item.getName());
                        events.add(SimpleConditionEvent.violated(item, message));
                    }
                }
            });
}
