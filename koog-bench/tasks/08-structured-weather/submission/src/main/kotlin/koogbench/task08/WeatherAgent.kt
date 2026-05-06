package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import ai.koog.agents.core.tools.ToolRegistry
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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

private val exampleForecasts = listOf(
    WeatherForecast(
        temperature = 21,
        conditions = "sunny",
        precipitation = 0,
        latLon = WeatherForecast.LatLon(lat = 40.7128, lon = -74.0060),
        pollution = WeatherForecast.Pollution.Medium,
    ),
    WeatherForecast(
        temperature = 14,
        conditions = "cloudy",
        precipitation = 35,
        latLon = WeatherForecast.LatLon(lat = 51.5074, lon = -0.1278),
        pollution = WeatherForecast.Pollution.Low,
    ),
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentStrategy = strategy("weather-forecast") {
        val renderRequest by node<WeatherForecastRequest, String> { request ->
            """
            Provide a structured weather forecast for ${request.city}, ${request.country}.
            Return a realistic forecast that matches the requested schema exactly.
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "weather-forecast-llm",
            examples = exampleForecasts,
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast> { result ->
            result.getOrThrow().structure
        }

        edge(nodeStart forwardTo renderRequest)
        edge(renderRequest forwardTo requestForecast)
        edge(requestForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("weather-forecast") {
            system(
                """
                You are a weather forecasting assistant.
                Produce plausible but fictional weather forecasts in the requested schema.
                """.trimIndent()
            )
        },
        model = ai.koog.prompt.executor.clients.openai.OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 5,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = agentStrategy,
        toolRegistry = ToolRegistry.EMPTY,
        installFeatures = installExtraFeatures,
    )
}
