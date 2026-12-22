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
    compileOnly(libs.org.jspecify)
    errorprone(libs.com.google.errorprone.core)
    errorprone(libs.com.uber.nullaway)

    testCompileOnly(libs.org.jspecify)
    testImplementation(libs.projectlombok.lombok)
    testAnnotationProcessor(libs.projectlombok.lombok)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        option("NullAway:OnlyNullMarked", "true")
        option("NullAway:JSpecifyMode", "true")
    }
}

tasks.named<JavaCompile>("compileJava").configure {
    options.errorprone {
        error("NullAway")
    }
}

tasks.named<JavaCompile>("compileTestJava").configure {
    options.errorprone {
        disable("NullAway")
    }
}

// JaCoCo — 리포트 생성만 공통 제공하며 커버리지 검증 게이트는 coverage-conventions 로 opt-in 분리한다.
tasks.withType<JacocoReport>().configureEach {
    dependsOn(tasks.named("test"))
    excludeGeneratedClasses()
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
