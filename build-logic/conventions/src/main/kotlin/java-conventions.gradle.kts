import net.ltgt.gradle.errorprone.errorprone

plugins {
    java
    idea
    jacoco
    checkstyle
    alias(libs.plugins.net.ltgt.errorprone)
    alias(libs.plugins.spotless)
}

java.toolchain.languageVersion = JavaLanguageVersion.of(25)

// repositories 는 루트 allprojects 로 통합했다 (ADR-0004).

dependencies {
    // Library
    implementation(libs.projectlombok.lombok)
    annotationProcessor(libs.projectlombok.lombok)

    // Static Analysis
    errorprone(libs.com.google.errorprone.core)
    errorprone(libs.com.uber.nullaway)

    testImplementation(libs.projectlombok.lombok)
    testAnnotationProcessor(libs.projectlombok.lombok)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        // 알려진 하자 — 이 프로젝트의 패키지가 아니라 NullAway 자신의 패키지를 가리킨다.
        // 무행위변경 계약에 따라 의도적으로 그대로 이관한다.
        // ADR-0004 및 후속 이슈 #67 참조
        option("NullAway:AnnotatedPackages", "com.uber")
    }
}

// JaCoCo — 리포트 생성만 공통 제공하며 커버리지 검증 게이트는 coverage-conventions 로 opt-in 분리한다.
tasks.withType<JacocoReport>().configureEach {
    dependsOn(tasks.named("test"))
    classDirectories.setFrom(
        files(
            classDirectories.files.map {
                fileTree(it) {
                    // jOOQ 생성 클래스 제외 (Checkstyle·Spotless·ADR-0002 와 기준 통일)
                    exclude("**/generated/**")
                }
            },
        ),
    )
}

// Checkstyle
checkstyle {
    toolVersion = libs.versions.checkstyle.get()
    configFile = rootProject.file("config/checkstyle/checkstyle.xml")
    isIgnoreFailures = false
}
tasks.withType<Checkstyle>().configureEach {
    // jOOQ 생성 소스 제외
    exclude("**/generated/**")
}

spotless {
    java {
        target("**/*.java")
        targetExclude("**/build/**", "**/generated/**")
        palantirJavaFormat(libs.versions.palantir.java.format.get())
    }
}
