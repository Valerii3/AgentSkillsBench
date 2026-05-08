package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.dsl.builder.AIAgentGraphStrategyBuilder
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.nodeLLMRequestStructured
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.ExperimentalStdlibApi
import kotlin.reflect.typeOf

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

private val forecastExamples = listOf(
    WeatherForecast(
        temperature = 18,
        conditions = "partly cloudy",
        precipitation = 20,
        latLon = WeatherForecast.LatLon(52.3676, 4.9041),
        pollution = WeatherForecast.Pollution.Low,
    ),
    WeatherForecast(
        temperature = 29,
        conditions = "clear",
        precipitation = null,
        latLon = WeatherForecast.LatLon(35.6895, 139.6917),
        pollution = WeatherForecast.Pollution.Medium,
    ),
)

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val builder = AIAgentGraphStrategyBuilder(
        name = "structured-weather",
        inputType = typeOf<WeatherForecastRequest>(),
        outputType = typeOf<WeatherForecast>(),
        toolSelectionStrategy = ToolSelectionStrategy.ALL,
    )

    with(builder) {
        val formatRequest by node<WeatherForecastRequest, String>(name = "format-weather-request") { request ->
            """
            Provide a plausible weather forecast for ${request.city}, ${request.country}.
            Return a structured forecast with:
            - temperature as an integer in Celsius
            - conditions as a short lowercase weather description
            - precipitation as an integer percentage or null if dry
            - latLon as the city's approximate latitude/longitude
            - pollution as one of None, Low, Medium, High
            """.trimIndent()
        }

        val structuredForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request-structured-forecast",
            examples = forecastExamples,
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>(
            name = "unwrap-structured-forecast",
        ) { result ->
            result.getOrThrow().structure
        }

        edge(nodeStart forwardTo formatRequest)
        edge(formatRequest forwardTo structuredForecast)
        edge(structuredForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = builder.build(),
        responseProcessor = null,
        toolRegistry = ToolRegistry.EMPTY,
        id = null,
        systemPrompt = "You generate concise, plausible weather forecasts as structured data only.",
        temperature = 0.0,
        numberOfChoices = 1,
        maxIterations = 3,
        installFeatures = installExtraFeatures,
    )
}
