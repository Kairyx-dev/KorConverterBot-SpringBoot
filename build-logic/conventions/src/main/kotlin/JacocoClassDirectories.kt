import org.gradle.testing.jacoco.tasks.JacocoReportBase

private const val GENERATED_CLASSES_PATTERN = "**/generated/**"

// jOOQ 생성 클래스 제외 (Checkstyle·Spotless·ADR-0002 와 기준 통일).
// JacocoReport(java-conventions) 와 JacocoCoverageVerification(coverage-conventions) 이
// 동일한 제외 패턴을 공유하면서도 플러그인 선언 순서에 독립적으로 동작하도록 공통 확장으로 제공한다.
// classDirectories.files 를 즉시 평가하지 않고 원본 입력을 FileCollection -> FileTree.matching 으로
// 지연 필터링해 compileJava·processResources·classes·jooqCodegen 등의 builtBy 태스크 의존성을 보존한다.
internal fun JacocoReportBase.excludeGeneratedClasses() {
    val originalClassDirectories = project.files(classDirectories.from.toList())
    classDirectories.setFrom(
        originalClassDirectories.asFileTree.matching {
            exclude(GENERATED_CLASSES_PATTERN)
        },
    )
}
