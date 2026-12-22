// 비-Spring 순수 Java 코어 모듈(:domain, :application) 전용 테스트 의존성 컨벤션.
// Spring 모듈은 spring-conventions의 spring-boot-starter-test로 JUnit/AssertJ를 제공받는다.
// precompiled script 컴파일 시점에 testImplementation/testRuntimeOnly 구성을 인식하려면
// java 플러그인 멱등 재선언이 필요하다. useJUnitPlatform()은 Spring 모듈도 필요하므로 java-conventions에 유지한다.
plugins {
    java
}

dependencies {
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.jupiter.engine)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.assertj)
}
