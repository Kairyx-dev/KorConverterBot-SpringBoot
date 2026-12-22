/// Logback 설정 보조 및 OpenTelemetry 로그 브리지 구성을 담당하는 횡단 로깅 패키지.
///
/// ## 설계 경계
/// - 로깅·관측(OpenTelemetry, Logback) 인프라는 `:domain`과 `:application`에 침투시키지 않고
///   `:configuration` 모듈에 격리한다.
/// - [OpenTelemetryAppenderInstaller]는 `AutoConfiguration.imports`를 통해 자동 등록되어
///   Spring 관리 [io.opentelemetry.api.OpenTelemetry] SDK를 Logback Appender에 연결하고,
///   [TimeZoneDefiner]는 `logback-spring.xml`이 참조하는 JVM 기본 타임존 프로퍼티를 제공한다.
@NullMarked
package org.specter.converter.configuration.logging;

import org.jspecify.annotations.NullMarked;
