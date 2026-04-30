plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

val koogVersion: String by rootProject.extra

dependencies {
    api("ai.koog:koog-agents:$koogVersion")
    api("ai.koog:agents-test:$koogVersion")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    api(kotlin("test"))
    api("org.junit.jupiter:junit-jupiter:5.10.2")
    api("io.mockk:mockk:1.14.7")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
    api("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
}
