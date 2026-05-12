package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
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

private val weatherModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "structured-weather-forecast",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Schema.JSON.Basic,
    ),
    contextLength = 16_384L,
    maxOutputTokens = 1_024L,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val preparePrompt by node<WeatherForecastRequest, Unit> { input ->
            llm.writeSession {
                rewritePrompt {
                    prompt("weather_forecast_request") {
                        system(
                            "You are a weather forecasting assistant. " +
                                "Return only a structured forecast for the requested location."
                        )
                        user("Forecast weather for ${input.city}, ${input.country}.")
                    }
                }
            }
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>()

        edge(nodeStart forwardTo preparePrompt)
        edge(preparePrompt forwardTo requestForecast)
        edge(
            requestForecast forwardTo nodeFinish onCondition { it.isSuccess } transformed {
                it.getOrThrow().structure
            }
        )
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = weatherModel,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}
