package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("WeatherForecastRequest")
@LLMDescription("Structured weather forecast request containing a city and country.")
data class WeatherForecastRequest(
    @property:LLMDescription("City name to forecast weather for.")
    val city: String,
    @property:LLMDescription("Country name for the requested city.")
    val country: String,
)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Weather forecast for a requested location.")
data class WeatherForecast(
    @property:LLMDescription("Forecast temperature in Celsius.")
    val temperature: Int,
    @property:LLMDescription("General weather conditions.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation as a percentage, or null when unavailable.")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude of the requested location.")
    val latLon: LatLon,
    @property:LLMDescription("Pollution level for the requested location.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Latitude and longitude pair.")
    data class LatLon(
        @property:LLMDescription("Latitude in decimal degrees.")
        val lat: Double,
        @property:LLMDescription("Longitude in decimal degrees.")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    @LLMDescription("Air pollution level.")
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
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
        val formatRequest by node<WeatherForecastRequest, Message.User>("format-request") { request ->
            Message.User(
                """
                Provide a realistic weather forecast for ${request.city}, ${request.country}.
                Return a single structured forecast that matches the expected schema.
                """.trimIndent(),
            )
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>("request-forecast")

        val extractForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("extract-forecast") { result ->
            result.getOrThrow().structure
        }

        edge(nodeStart forwardTo formatRequest)
        edge(formatRequest forwardTo requestForecast)
        edge(requestForecast forwardTo extractForecast)
        edge(extractForecast forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system("You are a weather forecasting assistant. Return accurate structured forecasts.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}
