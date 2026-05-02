/**
 * Convention plugin shared by every koog-bench task.
 *
 * Wires up three source sets:
 *   - `solution`   : hidden golden code      (solution/src/main/kotlin)
 *   - `submission` : candidate-generated code (submission/src/main/kotlin)
 *   - `tests`      : the harness's behavioral tests, compiled twice:
 *       - `goldenTest`     compiles tests against the solution
 *       - `submissionTest` compiles the same tests against the submission
 */
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin {
    jvmToolchain(17)
}

val harnessProject = project(":harness")

val solutionSourceSet = sourceSets.create("solution") {
    java.srcDir("solution/src/main/kotlin")
}

val submissionSourceSet = sourceSets.create("submission") {
    java.srcDir("submission/src/main/kotlin")
}

val goldenTestSources = sourceSets.create("goldenTest") {
    java.srcDir("tests/src/test/kotlin")
    resources.srcDir("tests/src/test/resources")
    compileClasspath += solutionSourceSet.output
    runtimeClasspath += solutionSourceSet.output
}

val submissionTestSources = sourceSets.create("submissionTest") {
    java.srcDir("tests/src/test/kotlin")
    resources.srcDir("tests/src/test/resources")
    compileClasspath += submissionSourceSet.output
    runtimeClasspath += submissionSourceSet.output
}

dependencies {
    "solutionImplementation"(harnessProject)
    "submissionImplementation"(harnessProject)
    "goldenTestImplementation"(harnessProject)
    "submissionTestImplementation"(harnessProject)
    // Bind kotlin-test to JUnit 5 explicitly. Kotlin's auto-detection of
    // `kotlin("test")` only fires for the standard `test` source set; our
    // custom `goldenTest`/`submissionTest` source sets need the binding
    // declared here, where they're created.
    "goldenTestImplementation"(kotlin("test-junit5"))
    "submissionTestImplementation"(kotlin("test-junit5"))
}

tasks.register<Test>("goldenTest") {
    description = "Run behavioral tests against the hidden golden solution."
    group = "verification"
    testClassesDirs = goldenTestSources.output.classesDirs
    classpath = goldenTestSources.runtimeClasspath
    useJUnitPlatform()
}

tasks.register<Test>("submissionTest") {
    description = "Run behavioral tests against the candidate's submission."
    group = "verification"
    testClassesDirs = submissionTestSources.output.classesDirs
    classpath = submissionTestSources.runtimeClasspath
    useJUnitPlatform()
    onlyIf {
        val src = file("submission/src/main/kotlin")
        src.exists() && src.walkTopDown().any { it.isFile && it.extension == "kt" }
    }
}
