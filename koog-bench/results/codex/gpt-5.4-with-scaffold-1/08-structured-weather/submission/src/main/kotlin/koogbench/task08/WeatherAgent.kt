package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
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
        conditions = "partly cloudy",
        precipitation = 20,
        latLon = WeatherForecast.LatLon(52.3676, 4.9041),
        pollution = WeatherForecast.Pollution.Low,
    ),
    WeatherForecast(
        temperature = 31,
        conditions = "hot and dry",
        precipitation = 0,
        latLon = WeatherForecast.LatLon(25.2048, 55.2708),
        pollution = WeatherForecast.Pollution.Medium,
    ),
)

private val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
    val buildPrompt by node<WeatherForecastRequest, String>("build-weather-request") { request ->
        """
        Produce a realistic but fictional weather forecast for the requested location.
        Return only the structured weather forecast.

        City: ${request.city}
        Country: ${request.country}
        """.trimIndent()
    }

    val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
        name = "request-structured-forecast",
        examples = exampleForecasts,
    )

    val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("unwrap-forecast") { result ->
        result.getOrThrow().structure
    }

    edge(nodeStart forwardTo buildPrompt)
    edge(buildPrompt forwardTo requestForecast)
    edge(requestForecast forwardTo unwrapForecast)
    edge(unwrapForecast forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("structured-weather-forecast") {
            system(
                """
                You are a weather forecasting assistant.
                Generate a plausible forecast for the requested city and country.
                The forecast must match the requested Kotlin schema exactly.
                Use precipitation as a percentage from 0 to 100 when it is known.
                Use one of these pollution values exactly: None, Low, Medium, High.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = weatherStrategy,
        installFeatures = installExtraFeatures,
    )
}
