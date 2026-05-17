package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Structured weather forecast for a city")
data class WeatherForecast(
    @property:LLMDescription("Temperature in Celsius as an integer")
    val temperature: Int,
    @property:LLMDescription("Short weather conditions summary")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation as a whole-number percentage, if known")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude coordinates for the requested city")
    val latLon: LatLon,
    @property:LLMDescription("Air pollution level for the requested city")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Geographic coordinates")
    data class LatLon(
        @property:LLMDescription("Latitude in decimal degrees")
        val lat: Double,
        @property:LLMDescription("Longitude in decimal degrees")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    enum class Pollution {
        None,
        Low,
        Medium,
        High,
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val weatherForecastStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val prepareRequest = node<WeatherForecastRequest, String>("prepareRequest") { request ->
            buildString {
                appendLine("Provide a structured weather forecast for the following location.")
                appendLine("City: ${request.city}")
                appendLine("Country: ${request.country}")
                append("Return the forecast using the requested schema.")
            }
        }
        val getStructuredForecast =
            nodeLLMRequestStructured<WeatherForecast>("getStructuredForecast")

        edge(nodeStart forwardTo prepareRequest)
        edge(prepareRequest forwardTo getStructuredForecast)
        edge(getStructuredForecast forwardTo nodeFinish transformed { result ->
            result.getOrThrow().data
        })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = weatherForecastStrategy,
        systemPrompt =
            "You are a weather assistant. Return only a valid WeatherForecast structured response.",
        installFeatures = installExtraFeatures,
    )
}
