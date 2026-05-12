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
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Structured weather forecast for a requested location.")
data class WeatherForecast(
    @property:LLMDescription("Air temperature in whole degrees Celsius.")
    val temperature: Int,
    @property:LLMDescription("Short plain-language weather conditions such as sunny, cloudy, or rainy.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance or amount of precipitation as an integer, or null when unknown.")
    val precipitation: Int?,
    @property:LLMDescription("Approximate latitude and longitude for the requested city.")
    val latLon: LatLon,
    @property:LLMDescription("Overall air pollution level.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    @LLMDescription("Geographic coordinates.")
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
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val nodeBuildPrompt by node<WeatherForecastRequest, String> { request ->
            """
            Produce a weather forecast for ${request.city}, ${request.country}.
            Return only the structured forecast object.

            Requirements:
            - temperature must be a whole number in Celsius.
            - conditions should be a short descriptive phrase.
            - precipitation should be an integer or null when genuinely unknown.
            - latLon must contain approximate coordinates for the city.
            - pollution must be exactly one of: None, Low, Medium, High.
            """.trimIndent()
        }

        val nodeStructured by nodeLLMRequestStructured<WeatherForecast>(
            examples = listOf(
                WeatherForecast(
                    temperature = 21,
                    conditions = "partly cloudy",
                    precipitation = 20,
                    latLon = WeatherForecast.LatLon(lat = 48.8566, lon = 2.3522),
                    pollution = WeatherForecast.Pollution.Low,
                )
            )
        )

        val nodeUnwrap by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast> { result ->
            result.getOrElse { error ->
                throw IllegalStateException("Structured weather forecast generation failed", error)
            }.structure
        }

        edge(nodeStart forwardTo nodeBuildPrompt)
        edge(nodeBuildPrompt forwardTo nodeStructured)
        edge(nodeStructured forwardTo nodeUnwrap)
        edge(nodeUnwrap forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("weather-forecast-agent") {
                system(
                    """
                    You are a weather assistant that must answer with structured data.
                    Use reasonable approximate coordinates and a plausible forecast for the requested city.
                    Never return prose outside the requested schema.
                    """.trimIndent()
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 4,
        ),
        strategy = weatherStrategy,
        installFeatures = installExtraFeatures,
    )
}
