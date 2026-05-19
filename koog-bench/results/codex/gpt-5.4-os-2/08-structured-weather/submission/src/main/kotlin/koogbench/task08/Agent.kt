package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.asUserMessage
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val prepareRequest by node<WeatherForecastRequest, String> { request ->
            buildString {
                append("Provide a weather forecast for ")
                append(request.city)
                append(", ")
                append(request.country)
                append(". ")
                append("Return temperature in Celsius and include conditions, precipitation, latitude/longitude, and pollution.")
            }
        }

        val getStructuredForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "getStructuredForecast",
        )

        edge(nodeStart forwardTo prepareRequest)
        edge(prepareRequest forwardTo getStructuredForecast asUserMessage { it })
        edge(
            getStructuredForecast forwardTo nodeFinish
                onCondition { it.isSuccess }
                transformed { it.getOrThrow().data },
        )
    }

    val config = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system(
                "You are a weather assistant. Respond with structured forecast data for the requested location.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = weatherStrategy,
        installFeatures = installExtraFeatures,
    )
}
