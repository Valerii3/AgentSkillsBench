// Kotlin plugin versions come from buildSrc/build.gradle.kts (kotlin-gradle-plugin:2.0.21).
// Declaring them here too causes a "plugin already on classpath with unknown version" error.

val koogVersion = "0.8.0"
extra["koogVersion"] = koogVersion   // expose on rootProject.extra so harness/build.gradle.kts can read it

allprojects {
    group = "ai.koog.bench"
    version = "0.1.0"
}

subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            jvmToolchain(17)
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("passed", "failed", "skipped")
            showStandardStreams = true
        }
    }

    extensions.extraProperties["koogVersion"] = koogVersion
}
