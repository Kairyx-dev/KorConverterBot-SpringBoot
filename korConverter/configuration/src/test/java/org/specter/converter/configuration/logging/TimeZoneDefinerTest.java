package org.specter.converter.configuration.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.TimeZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// [TimeZoneDefiner]가 JVM 기본 타임존 ID를 반환하는 공개 계약을 검증하는 순수 단위 테스트.
class TimeZoneDefinerTest {

    @Test
    @DisplayName("getPropertyValue는 현재 JVM 기본 타임존의 ID를 반환한다")
    void returnsJvmDefaultTimeZoneId() {
        // given
        var definer = new TimeZoneDefiner();
        var original = TimeZone.getDefault();

        // when / then
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
            assertThat(definer.getPropertyValue()).isEqualTo("Asia/Seoul");

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            assertThat(definer.getPropertyValue()).isEqualTo("UTC");
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
