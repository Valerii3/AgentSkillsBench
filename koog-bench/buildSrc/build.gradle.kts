plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

// Kotlin must be >= what Koog 0.8.0 ships against (its stdlib is metadata-version 2.3.0).
// Otherwise the compiler errors with "Module was compiled with an incompatible version of Kotlin".
dependencies {
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.10")
    implementation("org.jetbrains.kotlin:kotlin-serialization:2.3.10")
}
