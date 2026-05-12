package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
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

private val weatherForecastStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather forecast") {
    val nodeForecast by nodeLLMRequest<WeatherForecast> { request ->
        """
        Return a weather forecast for ${request.city}, ${request.country}.

        The response must conform to the WeatherForecast schema with:
        - temperature as an integer
        - conditions as a short weather description
        - precipitation as an integer or null
        - latLon with latitude and longitude
        - pollution as one of None, Low, Medium, High
        """.trimIndent()
    }

    edge(nodeStart forwardTo nodeForecast)
    edge(nodeForecast forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> = AIAgent(
    promptExecutor = executor,
    strategy = weatherForecastStrategy,
) {
    installExtraFeatures()
}
