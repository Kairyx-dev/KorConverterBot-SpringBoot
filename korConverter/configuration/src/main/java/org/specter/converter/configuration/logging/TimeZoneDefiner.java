package org.specter.converter.configuration.logging;

import ch.qos.logback.core.spi.ContextAwareBase;
import ch.qos.logback.core.spi.PropertyDefiner;
import java.util.TimeZone;

/// `logback-spring.xml`의 `<define>` 요소에 JVM 기본 타임존 ID를 제공하는 Logback [PropertyDefiner].
///
/// 로깅 프레임워크 종속 구현을 `:configuration` 모듈에 격리하며,
/// 타임스탬프 패턴 출력 시 실행 환경의 [TimeZone#getDefault] 식별자를 반환한다.
public class TimeZoneDefiner extends ContextAwareBase implements PropertyDefiner {

    @Override
    public String getPropertyValue() {
        return TimeZone.getDefault().getID();
    }
}
