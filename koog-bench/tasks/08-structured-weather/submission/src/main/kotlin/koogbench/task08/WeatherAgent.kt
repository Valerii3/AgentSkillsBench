package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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

private val weatherForecastStrategy =
    strategy<WeatherForecastRequest, WeatherForecast>("task08 structured weather") {
        val forecast by nodeLLMRequest<WeatherForecast> { request ->
            """
            Return a weather forecast for the requested location as structured data.

            City: ${request.city}
            Country: ${request.country}

            The response must match the WeatherForecast schema exactly.
            """.trimIndent()
        }

        edge(nodeStart forwardTo forecast)
        edge(forecast forwardTo nodeFinish)
    }

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> =
    AIAgent(
        promptExecutor = executor,
        strategy = weatherForecastStrategy,
    ) {
        installExtraFeatures()
    }
