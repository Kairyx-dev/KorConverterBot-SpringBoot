/// 애플리케이션 실행 진입점(`:boot`) 패키지.
///
/// ## 부트스트랩 및 조립 계약
/// - 이 패키지는 얇은 실행 셸 역할만 수행하며 비즈니스 로직이나 수동 컴포넌트 스캔 범위를 확장하지 않는다.
/// - 각 모듈(`:adapter-bot`, `:adapter-persistence`, `:configuration`)의 빈은 교차 모듈 `@ComponentScan` 대신
///   각 모듈의 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`에
///   선언된 `@AutoConfiguration` 클래스를 통해 자동 조립된다.
@NullMarked
package org.specter.converter.boot;

import org.jspecify.annotations.NullMarked;
