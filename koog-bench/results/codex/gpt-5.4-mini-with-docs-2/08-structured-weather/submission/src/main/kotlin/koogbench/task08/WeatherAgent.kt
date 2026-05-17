package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("A structured weather forecast for a city and country.")
data class WeatherForecast(
    @property:LLMDescription("Temperature in degrees Celsius.")
    val temperature: Int,
    @property:LLMDescription("Weather conditions such as sunny, cloudy, or rainy.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation in percent, or null when not applicable.")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude of the forecast location.")
    val latLon: LatLon,
    @property:LLMDescription("Air pollution level.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    data class LatLon(
        @property:LLMDescription("Latitude of the location.")
        val lat: Double,
        @property:LLMDescription("Longitude of the location.")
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

data class WeatherForecastRequest(val city: String, val country: String)

private val structuredForecastExamples = listOf(
    WeatherForecast(
        temperature = 22,
        conditions = "sunny",
        precipitation = 0,
        latLon = WeatherForecast.LatLon(lat = 52.3676, lon = 4.9041),
        pollution = WeatherForecast.Pollution.Low,
    ),
    WeatherForecast(
        temperature = 14,
        conditions = "cloudy",
        precipitation = 35,
        latLon = WeatherForecast.LatLon(lat = 51.5072, lon = -0.1276),
        pollution = WeatherForecast.Pollution.Medium,
    ),
)

private val weatherModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Schema.JSON.Standard,
    ),
    contextLength = 128_000,
)

private val weatherSystemPrompt = """
    You are a weather assistant that returns realistic, fictional forecasts.
    Use the requested city and country to infer a plausible forecast.
    Keep the response strictly structured and make the values internally consistent.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val buildPrompt by node<WeatherForecastRequest, String>("build-weather-prompt") { request ->
            """
            Provide a weather forecast for ${request.city}, ${request.country}.
            Include realistic values for temperature, precipitation, coordinates, and pollution.
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request-structured-forecast",
            examples = structuredForecastExamples,
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>(
            "unwrap-structured-forecast",
        ) { result ->
            result.getOrThrow().data
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge(requestForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = weatherModel,
        systemPrompt = weatherSystemPrompt,
        strategy = weatherStrategy,
    ) {
        installExtraFeatures()
    }
}
