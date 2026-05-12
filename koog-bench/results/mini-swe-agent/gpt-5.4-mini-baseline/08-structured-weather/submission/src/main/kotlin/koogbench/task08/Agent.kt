package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.strategy
import ai.koog.agents.core.dsl.nodeLLMRequestStructured
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.model.OpenAIModels
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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

data class WeatherForecastRequest(val city: String, val country: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> = strategy("weather-forecast") {
    installExtraFeatures()

    val prepareRequest = node<String, String>("prepareRequest") { request ->
        "Provide a structured weather forecast for ${request.city}, ${request.country}."
    }

    val getStructuredForecast = nodeLLMRequestStructured<WeatherForecast>("getStructuredForecast") {
        model = OpenAIModels.Chat.GPT4oMini
        prompt("""
            You are a weather assistant. Return only data matching the WeatherForecast schema.
        """.trimIndent())
    }

    edge(nodeStart, prepareRequest)
    edge(prepareRequest, getStructuredForecast)
    edge(getStructuredForecast, nodeFinish)
}.build(executor)
