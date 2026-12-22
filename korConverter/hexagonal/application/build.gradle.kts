plugins {
    id("java-conventions")
    id("test-conventions")
    id("coverage-conventions")
}

dependencies {
    implementation(project(":domain"))

    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.junit)
}
