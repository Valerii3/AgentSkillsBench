package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String) {
    override fun toString(): String =
        "Provide a realistic weather forecast for $city, $country. " +
            "Return only structured WeatherForecast data with an integer " +
            "temperature in Celsius, a short conditions string, optional " +
            "precipitation percentage, approximate latitude/longitude, and " +
            "pollution level."
}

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

private val weatherForecastStrategy = strategy<WeatherForecastRequest, WeatherForecast>(
    "task08-structured-weather",
) {
    val nodeForecast by nodeLLMRequest<WeatherForecast>()

    edge(nodeStart forwardTo nodeForecast)
    edge(nodeForecast forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> =
    GraphAIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = weatherForecastStrategy,
    ) {
        installExtraFeatures()
    }
