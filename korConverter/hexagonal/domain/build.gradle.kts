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

// 도메인 계층 외부 의존 금지
dependencies {
    testImplementation(libs.jqwik)
}
