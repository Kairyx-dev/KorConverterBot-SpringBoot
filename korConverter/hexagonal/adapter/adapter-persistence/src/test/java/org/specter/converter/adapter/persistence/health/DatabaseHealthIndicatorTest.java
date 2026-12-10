package org.specter.converter.adapter.persistence.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import org.jooq.DSLContext;
import org.jooq.exception.DataAccessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.specter.converter.adapter.persistence.AdapterTestBase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;

/// [DatabaseHealthIndicator]의 정상 연결 시 `UP` 반환과 쿼리 예외 시 `DOWN` 및 원인 예외 보고 계약을 검증한다.
@SpringBootTest(classes = AdapterTestBase.AdapterTestConfig.class)
class DatabaseHealthIndicatorTest extends AdapterTestBase {

    @Autowired
    DatabaseHealthIndicator healthIndicator;

    @Test
    @DisplayName("정상 DB 연결 상태에서는 통합 컨텍스트 빈이 UP 상태를 반환한다")
    void healthReturnsUpWhenDatabaseIsReachable() {
        var health = healthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
    }

    @Test
    @DisplayName("쿼리 실행 중 예외가 발생하면 DOWN 상태와 원인 예외 정보를 반환한다")
    void healthReturnsDownWithCauseWhenQueryFails() {
        var failingDsl = mock(DSLContext.class);
        var cause = new DataAccessException("connection refused");
        given(failingDsl.selectOne()).willThrow(cause);
        var indicator = new DatabaseHealthIndicator(failingDsl);

        var health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("error", cause.getClass().getName() + ": " + cause.getMessage());
    }
}
