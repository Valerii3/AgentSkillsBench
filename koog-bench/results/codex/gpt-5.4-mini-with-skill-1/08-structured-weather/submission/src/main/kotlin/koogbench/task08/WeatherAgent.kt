package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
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
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val nodePrompt by node<WeatherForecastRequest, String>(name = "renderPrompt") { input ->
            """
            Generate a weather forecast for ${input.city}, ${input.country}.
            Return a realistic forecast as structured data only.
            Include:
            - temperature in degrees Celsius
            - weather conditions
            - optional precipitation percentage
            - latitude/longitude for the city
            - pollution level
            """.trimIndent()
        }

        val nodeForecast by nodeLLMRequestStructured<WeatherForecast>(name = "structuredForecast")

        edge(nodeStart forwardTo nodePrompt)
        edge(nodePrompt forwardTo nodeForecast)
        edge(nodeForecast forwardTo nodeFinish transformed { it.getOrThrow().structure })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}
