import com.google.cloud.tools.jib.gradle.JibTask
import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    java
    // Spring Boot 플러그인 재선언은 의도된 것이다. precompiled script plugin 의
    // 타입 접근자(springBoot {})는 자기 plugins {} 블록에 선언된 플러그인에서만 생성되므로,
    // spring-conventions 가 이미 적용했더라도 여기서 빼면
    // Unresolved reference 'springBoot' 로 컴파일이 실패한다. 적용 자체는 멱등이다.
    // 중복으로 보인다는 이유로 제거하지 말 것 — ADR-0004 참조
    // 이 묶음은 spring-conventions 뒤에 선언해야 한다 — BootJar/BootRun.enabled 가 spring(false) → boot(true)
    // configureEach 순서로 결정되며, 순서가 바뀌면 bootJar/bootRun 이 조용히 SKIPPED 된다.
    alias(libs.plugins.springframework.boot)
    alias(libs.plugins.com.google.cloud.tools.jib)
}

tasks.withType<BootJar>().configureEach {
    enabled = true
}

val rootProjectDir = rootProject.projectDir
tasks.withType<BootRun>().configureEach {
    enabled = true
    workingDir = rootProjectDir
}

// Jib 3.5.5 태스크(BuildTarTask, BuildImageTask, BuildDockerTask)는 직렬화 시 DefaultProject를
// 참조해 Configuration Cache와 비호환이다(GoogleContainerTools/jib#3132).
// 로컬에서 별도 플래그 없이 Jib 태스크를 호출해도 빌드가 실패하지 않도록 예외를 선언한다.
tasks.withType<JibTask>().configureEach {
    notCompatibleWithConfigurationCache(
        "Jib tasks reference DefaultProject at serialization time (GoogleContainerTools/jib#3132)",
    )
}

springBoot {
    buildInfo()
}

jib {
    from {
        image = "amazoncorretto:25.0.1-alpine"
    }

    to {
        image = "kor-bot-spring"
        tags = setOf("${project.version}")
    }

    container {
        creationTime.set("USE_CURRENT_TIMESTAMP")
        ports = listOf("8081")
        workingDirectory = "/app"
    }
}
