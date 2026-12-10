plugins {
    id("java-conventions")
    id("test-conventions")
    id("coverage-conventions")
    alias(libs.plugins.pitest)
}

pitest {
    targetClasses.set(listOf("org.specter.converter.domain.*"))
    targetTests.set(listOf("org.specter.converter.domain.*"))
    mutationThreshold.set(65)
    junit5PluginVersion.set("1.2.1")
    pitestVersion.set(libs.versions.pitest.core.get())
}

// 도메인 계층 외부 의존 금지 (test-conventions와의 JUnit/AssertJ 중복 선언 정리는 ADR-0004 및 후속 이슈 #68 참조)
dependencies {
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.jupiter.engine)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.assertj)
    testImplementation(libs.jqwik)
}
