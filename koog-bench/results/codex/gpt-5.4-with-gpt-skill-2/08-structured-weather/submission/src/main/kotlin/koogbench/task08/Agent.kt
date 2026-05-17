package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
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
@LLMDescription("Structured weather forecast for a requested city")
data class WeatherForecast(
    @property:LLMDescription("Temperature in Celsius")
    val temperature: Int,
    @property:LLMDescription("Short weather conditions summary")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation as a percentage, if applicable")
    val precipitation: Int?,
    @property:LLMDescription("Approximate latitude and longitude for the requested city")
    val latLon: LatLon,
    @property:LLMDescription("Overall air pollution level")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Latitude and longitude coordinates")
    data class LatLon(
        @property:LLMDescription("Latitude in decimal degrees")
        val lat: Double,
        @property:LLMDescription("Longitude in decimal degrees")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    @LLMDescription("Air pollution severity")
    enum class Pollution {
        None,
        Low,
        Medium,
        High,
    }
}

private val weatherForecastStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
    val prepareRequest by node<WeatherForecastRequest, String>("prepareRequest") { request ->
        buildString {
            append("Provide a realistic but fictional weather forecast for ")
            append(request.city)
            append(", ")
            append(request.country)
            append(". Return only structured data that matches the WeatherForecast schema.")
        }
    }

    val getStructuredForecast by nodeLLMRequestStructured<WeatherForecast>("getStructuredForecast")

    edge(nodeStart forwardTo prepareRequest)
    edge(prepareRequest forwardTo getStructuredForecast)
    edge(getStructuredForecast forwardTo nodeFinish transformed { result -> result.getOrThrow().structure })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system(
                "You are a weather forecasting assistant. " +
                    "Return plausible forecast data and strictly follow the requested structured schema."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = weatherForecastStrategy,
    ) {
        installExtraFeatures()
    }
}
