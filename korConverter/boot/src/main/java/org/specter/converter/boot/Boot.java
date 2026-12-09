package org.specter.converter.boot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/// KorConverterBot Spring Boot 실행 진입점 클래스.
///
/// `@SpringBootApplication`은 `org.specter.converter.boot` 하위만 스캔하고,
/// 도메인·애플리케이션·어댑터·관측 빈은 각 모듈이 제공하는 `@AutoConfiguration`
/// (`AutoConfiguration.imports`)을 통해 명시적으로 조립한다.
@SpringBootApplication
public class Boot {

    /// Spring Boot 애플리케이션 컨텍스트를 기동한다.
    ///
    /// @param args 커맨드라인 실행 인자
    public static void main(String[] args) {
        SpringApplication.run(Boot.class, args);
    }
}
