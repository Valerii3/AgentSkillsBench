package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructuredWithUserText
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class WeatherForecastRequest(val city: String, val country: String)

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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val fixer = StructureFixingParser(
        model = OpenAIModels.Chat.GPT4oMini,
        retries = 2,
    )

    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather") {
        val buildPrompt by node<WeatherForecastRequest, String>("buildPrompt") { request ->
            """
            Create a plausible weather forecast for ${request.city}, ${request.country}.

            Return exactly one WeatherForecast object.
            Requirements:
            - `temperature` is an integer in Celsius.
            - `conditions` is a short weather summary in lowercase.
            - `precipitation` is an integer percentage from 0 to 100, or null if unknown.
            - `latLon` contains approximate latitude and longitude for the city.
            - `pollution` must be one of None, Low, Medium, or High.
            - Do not explain the answer outside the structured result.
            """.trimIndent()
        }
        val requestForecast by nodeLLMRequestStructuredWithUserText<WeatherForecast>(
            name = "requestForecast",
            examples = listOf(
                WeatherForecast(
                    temperature = 22,
                    conditions = "partly cloudy",
                    precipitation = 10,
                    latLon = WeatherForecast.LatLon(lat = 48.8566, lon = 2.3522),
                    pollution = WeatherForecast.Pollution.Low,
                ),
            ),
            fixingParser = fixer,
        )
        val unwrapForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("unwrapForecast") { result ->
            result.getOrThrow().structure
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge(requestForecast forwardTo unwrapForecast)
        edge(unwrapForecast forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("weather-forecast") {
                system(
                    """
                    You produce structured weather forecasts.
                    Infer a realistic forecast from the requested location and return only the schema-conforming result.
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
