package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.onCondition
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.prompt.executor.clients.openai.OpenAIModels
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
    strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val prepareRequest by node<WeatherForecastRequest, String> { request ->
            "Provide a weather forecast for ${request.city}, ${request.country}."
        }

        val getStructuredForecast by nodeLLMRequestStructured<WeatherForecast>()

        edge(nodeStart forwardTo prepareRequest)
        edge(prepareRequest forwardTo getStructuredForecast)
        edge(
            getStructuredForecast forwardTo nodeFinish
                onCondition { it.isSuccess }
                transformed { it.getOrThrow().structure },
        )
    }

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = weatherForecastStrategy,
        systemPrompt = "You are a weather forecast assistant. Return only structured weather data.",
    ) {
        installExtraFeatures()
    }
