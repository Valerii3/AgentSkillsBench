package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("A weather forecast for a specific city and country.")
data class WeatherForecast(
    @property:LLMDescription("Temperature in whole degrees Celsius.")
    val temperature: Int,
    @property:LLMDescription("Short weather conditions such as sunny, cloudy, rainy, or snowy.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation as a percentage from 0 to 100, or null when unavailable.")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude for the requested location.")
    val latLon: LatLon,
    @property:LLMDescription("Estimated pollution level for the location.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Latitude and longitude for the forecasted location.")
    data class LatLon(
        @property:LLMDescription("Latitude in decimal degrees.")
        val lat: Double,
        @property:LLMDescription("Longitude in decimal degrees.")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}

private val benchmarkModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "benchmark-structured-weather",
    capabilities = listOf(
        LLMCapability.Temperature,
        LLMCapability.Schema.JSON.Standard,
    ),
    contextLength = 128_000,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val buildPrompt by node<WeatherForecastRequest, String>("buildPrompt") { request ->
            """
            Produce a realistic weather forecast for ${request.city}, ${request.country}.
            Return only structured data that matches the WeatherForecast schema.
            Use plausible coordinates for the requested city.
            Precipitation must be a percentage from 0 to 100 or null.
            Pollution must be one of: None, Low, Medium, High.
            Keep conditions short and lower-case.
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "requestForecast",
            examples = listOf(
                WeatherForecast(
                    temperature = 18,
                    conditions = "cloudy",
                    precipitation = 35,
                    latLon = WeatherForecast.LatLon(52.3676, 4.9041),
                    pollution = WeatherForecast.Pollution.Low,
                )
            ),
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("unwrapForecast") { result ->
            result.getOrElse { error("Structured weather forecast request failed: ${it.message}") }.data
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge(requestForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("structured-weather-forecast") {
            system(
                """
                You are a weather forecasting assistant.
                Generate a plausible forecast from general knowledge without using tools or external APIs.
                Always answer with data that matches the WeatherForecast schema exactly.
                """.trimIndent()
            )
        },
        model = benchmarkModel,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = ToolRegistry.EMPTY,
        strategy = strategy,
        agentConfig = agentConfig,
    ) {
        installExtraFeatures()
    }
}
