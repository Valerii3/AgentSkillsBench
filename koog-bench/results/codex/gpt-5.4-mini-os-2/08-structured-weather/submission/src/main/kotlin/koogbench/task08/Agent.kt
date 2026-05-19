package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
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
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val prepareRequest by node<WeatherForecastRequest, String> { request ->
            "Provide a weather forecast for ${request.city}, ${request.country}."
        }

        val getStructuredForecast by nodeLLMRequestStructured<WeatherForecast>("getStructuredForecast")

        edge(nodeStart forwardTo prepareRequest)
        edge(prepareRequest forwardTo getStructuredForecast)
        edge(getStructuredForecast forwardTo nodeFinish transformed { result ->
            result.getOrThrow().structure
        })
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system("You are a weather forecast assistant.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = ToolRegistry.EMPTY,
        installFeatures = installExtraFeatures,
    )
}
