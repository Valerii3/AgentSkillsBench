package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.llm
import ai.koog.agents.core.dsl.builder.nodeFinish
import ai.koog.agents.core.dsl.builder.nodeStart
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("WeatherForecastRequest")
data class WeatherForecastRequest(val city: String, val country: String)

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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather") {
        val forecast by llm<WeatherForecast>(
            prompt = prompt("weather-forecast") {
                system(
                    "You are a weather forecasting assistant. " +
                        "Use the input location to produce a plausible forecast and return only " +
                        "structured data matching the WeatherForecast schema."
                )
                user(
                    "Generate a forecast for the requested city and country. " +
                        "Provide temperature in Celsius, a short conditions string, optional " +
                        "precipitation as a percentage, approximate latitude/longitude, and " +
                        "the pollution enum value."
                )
            },
        )

        edge(nodeStart forwardTo forecast)
        edge(forecast forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = weatherStrategy,
    ) {
        installExtraFeatures()
    }
}
