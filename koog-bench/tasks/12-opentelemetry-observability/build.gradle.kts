plugins {
    id("koogbench-task")
}

dependencies {
    "solutionImplementation"(platform("io.opentelemetry:opentelemetry-bom:1.51.0"))
    "submissionImplementation"(platform("io.opentelemetry:opentelemetry-bom:1.51.0"))
    "goldenTestImplementation"(platform("io.opentelemetry:opentelemetry-bom:1.51.0"))
    "submissionTestImplementation"(platform("io.opentelemetry:opentelemetry-bom:1.51.0"))

    "solutionImplementation"("io.opentelemetry:opentelemetry-sdk")
    "submissionImplementation"("io.opentelemetry:opentelemetry-sdk")
    "goldenTestImplementation"("io.opentelemetry:opentelemetry-sdk")
    "submissionTestImplementation"("io.opentelemetry:opentelemetry-sdk")
}
