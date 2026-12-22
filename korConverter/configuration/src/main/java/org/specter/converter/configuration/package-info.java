/// 애플리케이션 조립 루트(Composition Root) 및 횡단 관심사 설정 패키지.
///
/// ## 조립 및 프록시 경계 계약
/// - **AutoConfiguration 전용 등록**: `@ComponentScan` 대신 `@AutoConfiguration`과
///   `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`를 통해
///   도메인 서비스, Application Service, [java.time.Clock] (`Clock.systemUTC()`) 및 UseCase 프록시 빈을 조립한다.
/// - **동적 프록시 래핑 순서**: 모든 UseCase 빈은 JDK 동적 프록시([java.lang.reflect.Proxy])로
///   **바깥쪽 Micrometer `Observation` → 안쪽 `TransactionTemplate`** 순서로 감싸 관측 지표가
///   트랜잭션 시작·커밋 오버헤드까지 포괄하도록 한다.
/// - **쓰기/읽기 트랜잭션 분리**: Command UseCase는 기본 쓰기 `TransactionTemplate`,
///   CQRS Level 1 Query UseCase는 `readOnly = true` `TransactionTemplate`으로 분리한다.
/// - **횡단 관심사 격리**: Spring 트랜잭션·Micrometer `ObservationRegistry`는 이 계층(및 어댑터)에만
///   격리하며 `:domain`과 `:application`에 누출하지 않는다.
///
/// ## 명명 규약
/// - 모듈 조립 자동 설정 클래스는 `{DomainOrRole}AutoConfiguration`으로 명명한다(예: [ConverterBeanAutoConfiguration]).
@NullMarked
package org.specter.converter.configuration;

import org.jspecify.annotations.NullMarked;
