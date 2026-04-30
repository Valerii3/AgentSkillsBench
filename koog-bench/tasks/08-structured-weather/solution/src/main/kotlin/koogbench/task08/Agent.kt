package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Weather forecast for a location")
data class WeatherForecast(
    @property:LLMDescription("Temperature in Celsius") val temperature: Int,
    @property:LLMDescription("Conditions") val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation in %") val precipitation: Int?,
    @property:LLMDescription("Coordinates") val latLon: LatLon,
    val pollution: Pollution,
) {
    @Serializable @SerialName("LatLon")
    data class LatLon(
        @property:LLMDescription("Latitude") val lat: Double,
        @property:LLMDescription("Longitude") val lon: Double,
    )

    @Serializable @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val prepareRequest by node<WeatherForecastRequest, String> { req ->
            "Forecast for ${req.city}, ${req.country}"
        }
        val getStructured by nodeLLMRequestStructured<WeatherForecast>()

        nodeStart then prepareRequest then getStructured
        edge(getStructured forwardTo nodeFinish transformed { it.getOrThrow().data })
    }

    val cfg = AIAgentConfig(
        prompt = prompt("weather") {
            system("You are a weather forecasting assistant. Provide realistic but fictional forecasts.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 5,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = agentStrategy,
        agentConfig = cfg,
    ) {
        installExtraFeatures()
    }
}
