package org.specter.converter.adapter.persistence.health;

import java.util.Objects;
import org.jooq.DSLContext;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/// Spring Boot Actuator 헬스 엔드포인트에 데이터베이스 연결 상태를 보고하는 [HealthIndicator].
///
/// ## 동작 및 배치 계약
/// - jOOQ [DSLContext]로 최소 점검 쿼리(`SELECT 1`)를 실행해 성공 시 `UP`, 예외 발생 시
///   원인 예외를 포함한 `DOWN` 상태를 반환한다.
/// - 관측·헬스 체크 코드는 `:domain`과 `:application`에 두지 않고 DB 접근 책임을 가진
///   `:adapter-persistence` 모듈에 격리하며,
///   [org.specter.converter.adapter.persistence.configuration.PersistenceAutoConfiguration]에서 빈으로 등록한다.
public class DatabaseHealthIndicator implements HealthIndicator {

    private final DSLContext dsl;

    /// 연결 상태 점검에 사용할 jOOQ 컨텍스트를 주입받아 인디케이터를 생성한다.
    ///
    /// @param dsl jOOQ [DSLContext]
    public DatabaseHealthIndicator(DSLContext dsl) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
    }

    @Override
    public Health health() {
        try {
            dsl.selectOne().fetch();
            return Health.up().build();
        } catch (Exception e) {
            return Health.down(e).build();
        }
    }
}
