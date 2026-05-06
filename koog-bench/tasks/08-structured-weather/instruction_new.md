# Task 08 - Structured Weather Forecast Agent

## Goal

Build a Koog agent that returns a typed weather forecast object.

The user input is a structured request containing a city and country. The agent
should ask the model for a structured forecast and return a `WeatherForecast`,
not a string.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task08/
```

Expose this API:

```kotlin
package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

data class WeatherForecastRequest(val city: String, val country: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast>
```

Return a working `AIAgent<WeatherForecastRequest, WeatherForecast>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent so
the benchmark can attach tracing and test features.

## Task Behavior

The agent should:

- Accept a `WeatherForecastRequest`.
- Convert the request into a prompt for the model.
- Use Koog structured output to parse the model response into a
  `WeatherForecast`.
- Return the parsed `WeatherForecast` object.

Use a graph-based strategy and a structured-output LLM node for this task.

## Required Schema Contract

Define this serializable result type in package `koogbench.task08`:

```kotlin
@Serializable
@SerialName("WeatherForecast")
data class WeatherForecast(
    val temperature: Int,
    val conditions: String = "sunny",
    val precipitation: Int?,
    val latLon: LatLon,
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    data class LatLon(val lat: Double, val lon: Double)

    @Serializable
    @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}
```

You may add descriptions or annotations if useful, but the public type shape
must remain compatible with the schema above.

## Required Strategy Contract

Use Koog structured output so that the model response is parsed into the
WeatherForecast schema.

The agent must return the parsed WeatherForecast object directly. Do not
return a String, JSON text, or manually formatted response.

## Constraints

- Do not return `String` from the agent.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task08/
```
