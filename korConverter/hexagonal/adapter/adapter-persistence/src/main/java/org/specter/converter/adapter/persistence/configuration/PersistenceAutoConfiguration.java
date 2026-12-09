package org.specter.converter.adapter.persistence.configuration;

import org.jooq.DSLContext;
import org.specter.converter.adapter.persistence.health.DatabaseHealthIndicator;
import org.specter.converter.adapter.persistence.port.IgnoreUserPersistenceAdapter;
import org.specter.converter.adapter.persistence.port.IgnoreUserQueryAdapter;
import org.specter.converter.adapter.persistence.port.MessageLogRecordAdapter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

/// jOOQ 영속·조회·감사 로그 어댑터와 데이터베이스 헬스 인디케이터 빈을 등록하는 모듈 전용 `@AutoConfiguration` 클래스.
///
/// `@ComponentScan` 대신 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`로
/// 자동 로드되며, 영속 기술 세부([DSLContext])를 `:adapter-persistence` 모듈 내부에 캡슐화한다.
/// 트랜잭션 경계 부여와 UseCase 프록시 조립은 `configuration` 모듈이 전담한다.
@AutoConfiguration
public class PersistenceAutoConfiguration {

    /// [IgnoreUserPersistenceAdapter] (`LoadIgnoreUserPort`·`SaveIgnoreUserPort` 구현체) 빈을 등록한다.
    ///
    /// @param dsl            jOOQ [DSLContext]
    /// @param eventPublisher 동일 물리 트랜잭션 내 동기 도메인 이벤트 발행기
    /// @return [IgnoreUserPersistenceAdapter] 빈
    @Bean
    public IgnoreUserPersistenceAdapter ignoreUserPersistenceAdapter(
            DSLContext dsl, ApplicationEventPublisher eventPublisher) {
        return new IgnoreUserPersistenceAdapter(dsl, eventPublisher);
    }

    /// CQRS Level 1 직접 DTO 프로젝션 조회 어댑터([IgnoreUserQueryAdapter]) 빈을 등록한다.
    ///
    /// @param dsl jOOQ [DSLContext]
    /// @return [IgnoreUserQueryAdapter] 빈
    @Bean
    public IgnoreUserQueryAdapter ignoreUserQueryAdapter(DSLContext dsl) {
        return new IgnoreUserQueryAdapter(dsl);
    }

    /// 단방향 메시지 변환 감사 로그 기록 어댑터([MessageLogRecordAdapter]) 빈을 등록한다.
    ///
    /// @param dsl jOOQ [DSLContext]
    /// @return [MessageLogRecordAdapter] 빈
    @Bean
    public MessageLogRecordAdapter messageLogRecordAdapter(DSLContext dsl) {
        return new MessageLogRecordAdapter(dsl);
    }

    /// Actuator 데이터베이스 연결 상태 점검용 [DatabaseHealthIndicator] 빈을 등록한다.
    ///
    /// @param dsl jOOQ [DSLContext]
    /// @return [DatabaseHealthIndicator] 빈
    @Bean
    public DatabaseHealthIndicator databaseHealthIndicator(DSLContext dsl) {
        return new DatabaseHealthIndicator(dsl);
    }
}
