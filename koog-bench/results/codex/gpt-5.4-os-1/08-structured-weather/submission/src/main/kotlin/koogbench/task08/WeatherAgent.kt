package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.asUserMessage
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Structured weather forecast for a requested city and country.")
data class WeatherForecast(
    @property:LLMDescription("Air temperature in whole degrees Celsius.")
    val temperature: Int,
    @property:LLMDescription("Short summary of the weather conditions.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation as a whole-number percentage, or null if unknown.")
    val precipitation: Int?,
    @property:LLMDescription("Latitude and longitude of the requested location.")
    val latLon: LatLon,
    @property:LLMDescription("Air-pollution severity at the location.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Latitude and longitude coordinates.")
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val buildPrompt by node<WeatherForecastRequest, String> { request ->
            """
            Produce a plausible weather forecast for ${request.city}, ${request.country}.
            Return only structured weather data for that location.
            Use whole-number Celsius for temperature.
            Use a concise conditions string.
            Set precipitation to a whole-number percentage or null if unknown.
            Include the city's approximate latitude and longitude.
            Choose the pollution enum from: None, Low, Medium, High.
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request-weather-forecast",
            examples = listOf(
                WeatherForecast(
                    temperature = 21,
                    conditions = "partly cloudy",
                    precipitation = 20,
                    latLon = WeatherForecast.LatLon(52.3676, 4.9041),
                    pollution = WeatherForecast.Pollution.Low,
                )
            ),
        )

        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast> { result ->
            result.getOrThrow().structure
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast asUserMessage { it })
        edge(requestForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = agentStrategy,
        systemPrompt = """
            You generate structured weather forecasts.
            Do not ask follow-up questions.
            Infer a reasonable forecast from general knowledge and match the requested schema exactly.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
