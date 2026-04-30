rootProject.name = "koog-bench"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        maven("https://packages.jetbrains.team/maven/p/grazi/grazie-platform-public")
    }
}

include(":harness")

val taskIds = listOf(
    "00-demo",
    "01-payment-status",
    "02-switch",
    "03-tone",
    "04-calculator",
    "05-transaction-analysis",
    "06-money-transfer",
    "07-chat-memory",
    "08-structured-weather",
    "09-routing-via-graph",
    "10-routing-via-agents-as-tools",
)

taskIds.forEach { id ->
    include(":tasks:$id")
    project(":tasks:$id").projectDir = file("tasks/$id")
}
