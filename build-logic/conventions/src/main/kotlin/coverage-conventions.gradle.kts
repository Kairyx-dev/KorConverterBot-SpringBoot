// JaCoCo 커버리지 검증 게이트 컨벤션 플러그인 (명시적 opt-in, 이슈 #66 / #97 참조).
//
// 1. opt-in 분리 이유:
//    java-conventions 전역 기본 활성화 + 예외 모듈 opt-out 대신, ADR-0004 의
//    "각 모듈이 필요한 설정 묶음을 명시 선언한다"는 원칙에 따라 전용 컨벤션으로 분리한다.
//    각 모듈의 plugins {} 블록만 보고도 커버리지 게이트 대상 여부를 즉시 파악할 수 있다.
// 2. :boot 모듈 미적용 근거:
//    :boot 는 실행 진입점(main) 역할만 수행하며 @SpringBootTest 가 main 을 호출하지 않으므로,
//    억지 테스트나 불필요한 빌드 실패를 피하기 위해 coverage-conventions 를 선언하지 않는다.
//    :boot 에는 위반 규칙이 등록되지 않아 check 및 루트 전역 jacocoTestCoverageVerification
//    실행 시에도 6개 모듈 전체가 오류 없이 통과한다.
// 3. Fail-Closed 정책 근거:
//    Gradle JacocoReportBase 는 기본 onlyIf 조건으로 실행 데이터(*.exec)가 하나도 없으면
//    jacocoTestCoverageVerification 을 실패 대신 SKIPPED 로 조용히 통과시킨다.
//    테스트가 전부 삭제·비활성화되거나 실행 데이터가 생성되지 않은 상태의 거짓 통과를 차단하기 위해
//    setOnlyIf { true } 로 기본 스킵 조건을 해제하고, doFirst 에서 실행 데이터 존재 여부를
//    검사해 부재 시 GradleException 으로 즉시 실패시킨다.
plugins {
    // java·jacoco 플러그인 재선언은 의도된 멱등 선언이다.
    // java-conventions 선언 순서와 무관하게 독립 동작하며 precompiled script plugin 의
    // 태스크·타입 접근자가 정상 생성되도록 보장한다 — ADR-0004 참조.
    java
    jacoco
}

tasks.withType<JacocoCoverageVerification>().configureEach {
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

    // Gradle 기본 onlyIf(실행 데이터 존재 시에만 실행)를 해제해 실행 데이터 부재 시
    // SKIPPED 로 조용히 통과하는 것을 막고 doFirst 에서 Fail-Closed 로 실패시킨다.
    val projectPath = project.path
    setOnlyIf { true }
    doFirst {
        if (executionData.files.none { it.exists() }) {
            throw GradleException(
                "JaCoCo 실행 데이터(*.exec)를 찾을 수 없습니다($projectPath). " +
                    "커버리지 검증 전에 테스트가 실행되어 실행 데이터가 생성되어야 합니다.",
            )
        }
    }

    violationRules {
        rule {
            element = "BUNDLE"
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = 0.80.toBigDecimal()
            }
        }
    }
}

tasks.named("check") {
    dependsOn(tasks.named("jacocoTestCoverageVerification"))
}
