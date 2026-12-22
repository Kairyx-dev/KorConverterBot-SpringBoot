/// jOOQ 영속 어댑터 모듈의 Spring Boot 자동 설정 패키지.
///
/// ## 조립 계약
/// - **AutoConfiguration 전용 등록**: `@ComponentScan` 대신 `@AutoConfiguration`과
///   `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`로
///   영속·조회·감사 어댑터와 DB 헬스 인디케이터 빈을 등록한다.
/// - **의존 경계**: jOOQ [org.jooq.DSLContext]와 Spring [org.springframework.context.ApplicationEventPublisher]를
///   주입해 아웃바운드 어댑터를 구성하며, 트랜잭션 경계 조립은 `configuration` 모듈에 위임한다.
///
/// ## 명명 규약
/// - 모듈별 자동 설정 클래스는 `{Adapter}AutoConfiguration`으로 명명한다(예: [PersistenceAutoConfiguration]).
@NullMarked
package org.specter.converter.adapter.persistence.configuration;

import org.jspecify.annotations.NullMarked;
