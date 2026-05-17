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
import ai.koog.prompt.structure.StructuredResponse
import kotlin.reflect.typeOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Weather forecast for a requested city and country")
data class WeatherForecast(
    @property:LLMDescription("Temperature in whole degrees Celsius")
    val temperature: Int,
    @property:LLMDescription("Short weather conditions such as sunny, cloudy, rainy, or snowy")
    val conditions: String = "sunny",
    @property:LLMDescription("Precipitation probability percentage, or null when unknown")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude of the requested location")
    val latLon: LatLon,
    @property:LLMDescription("Air pollution level for the location")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Coordinates of the requested location")
    data class LatLon(
        @property:LLMDescription("Latitude in decimal degrees")
        val lat: Double,
        @property:LLMDescription("Longitude in decimal degrees")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}

private val exampleForecasts = listOf(
    WeatherForecast(
        temperature = 18,
        conditions = "partly cloudy",
        precipitation = 20,
        latLon = WeatherForecast.LatLon(lat = 52.3676, lon = 4.9041),
        pollution = WeatherForecast.Pollution.Low,
    ),
)

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val renderRequest by node<WeatherForecastRequest, String>("render-weather-request") { request ->
            buildString {
                appendLine("Create a weather forecast for the provided location.")
                appendLine("City: ${request.city}")
                appendLine("Country: ${request.country}")
                appendLine("Return realistic forecast values for this location.")
                appendLine("Temperature must be an integer in Celsius.")
                appendLine("Conditions should be concise plain text.")
                appendLine("Precipitation should be an integer percentage or null.")
                appendLine("Lat/lon must match the requested city and country.")
                appendLine("Pollution must be one of: None, Low, Medium, High.")
            }
        }

        val requestStructuredForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request-structured-forecast",
            examples = exampleForecasts,
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("unwrap-forecast") { result ->
            result.getOrThrow().data
        }

        edge(nodeStart forwardTo renderRequest)
        edge(renderRequest forwardTo requestStructuredForecast)
        edge(requestStructuredForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    return GraphAIAgent(
        inputType = typeOf<WeatherForecastRequest>(),
        outputType = typeOf<WeatherForecast>(),
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("structured-weather-forecast-agent") {
                system(
                    "You generate structured weather forecasts. " +
                        "Return values that fit the requested schema exactly, " +
                        "use Celsius for temperature, and keep conditions concise."
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 8,
        ),
        strategy = agentStrategy,
        installFeatures = installExtraFeatures,
    )
}
