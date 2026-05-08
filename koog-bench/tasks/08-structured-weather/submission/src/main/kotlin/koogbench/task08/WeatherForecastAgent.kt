package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.models.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Structured weather forecast for a requested city and country")
data class WeatherForecast(
    @property:LLMDescription("Air temperature in degrees Celsius")
    val temperature: Int,
    @property:LLMDescription("Overall weather conditions, for example sunny, cloudy, or rainy")
    val conditions: String = "sunny",
    @property:LLMDescription("Expected precipitation amount as an integer, or null if no precipitation is expected")
    val precipitation: Int?,
    @property:LLMDescription("Geographic coordinates for the forecast location")
    val latLon: LatLon,
    @property:LLMDescription("Pollution level for the forecast location")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Latitude and longitude pair")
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

@Serializable
@SerialName("WeatherForecastRequest")
@LLMDescription("Request for a weather forecast for a specific city and country")
data class WeatherForecastRequest(
    @property:LLMDescription("City to forecast")
    val city: String,
    @property:LLMDescription("Country to forecast")
    val country: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val exampleForecast = WeatherForecast(
        temperature = 19,
        conditions = "partly cloudy",
        precipitation = 25,
        latLon = WeatherForecast.LatLon(52.37, 4.90),
        pollution = WeatherForecast.Pollution.Low,
    )

    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather") {
        val buildPrompt by node<WeatherForecastRequest, String> { request ->
            buildString {
                append("Provide a concise but realistic weather forecast for ")
                append(request.city)
                append(", ")
                append(request.country)
                append(". ")
                append("Return the forecast as structured data only. ")
                append("Include temperature, conditions, precipitation, lat/lon, and pollution. ")
                append("If there is no precipitation expected, use null for precipitation.")
            }
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "requestForecast",
            examples = listOf(exampleForecast),
        )

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge((requestForecast forwardTo nodeFinish) transformed { it.getOrThrow().data })
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system("You are a weather forecasting assistant. Produce only structured weather forecast data.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 5,
        responseProcessor = null,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = strategy,
        agentConfig = agentConfig,
        installFeatures = installExtraFeatures,
    )
}
