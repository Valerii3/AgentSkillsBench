# Task 08 — Structured Weather Forecast Agent

## Objective

Build a Koog agent that returns a typed `WeatherForecast` object, not a string. The agent
uses `nodeLLMRequestStructured` so the framework parses the LLM's output into the schema.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task08/Agent.kt` exposing:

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

## Required schema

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
    @Serializable @SerialName("LatLon")
    data class LatLon(val lat: Double, val lon: Double)

    @Serializable @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}
```

(You may add `@LLMDescription` annotations as you wish.)

## Strategy

Use `strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast")` with two
nodes:

1. `prepareRequest` — turns the `WeatherForecastRequest` into a user prompt string.
2. `getStructuredForecast` — `nodeLLMRequestStructured<WeatherForecast>(...)` — finishes
   the agent with the structured result.

Use `OpenAIModels.Chat.GPT4oMini` (or equivalent).

## Acceptance criteria

`./gradlew :tasks:08-structured-weather:submissionTest` must pass:

- Calling `agent.run(WeatherForecastRequest("New York", "USA"))` returns a non-null
  `WeatherForecast` whose:
  - `temperature` equals 22.
  - `pollution` equals `Pollution.Low`.
  - `latLon.lat` ≈ 40.71, `latLon.lon` ≈ -74.01.

The mock executor will inject a JSON response matching the schema.

## Forbidden

- Returning `String` from the agent. Generic `AIAgent<*, String>` will fail the test.
- Stdin / file I/O.
