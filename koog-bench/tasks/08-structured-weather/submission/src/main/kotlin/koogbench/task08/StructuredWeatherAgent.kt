package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val agentStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val buildForecastPrompt by node<WeatherForecastRequest, String>("build-forecast-prompt") { request ->
            """
            Provide a realistic but fictional weather forecast for ${request.city}, ${request.country}.
            Use Celsius for temperature, percentage integers for precipitation when present, and real-looking latitude/longitude values for the location.
            Choose pollution from None, Low, Medium, or High.
            """.trimIndent()
        }

        val requestStructuredForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request-structured-forecast",
        )

        val extractForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("extract-forecast") { result ->
            result.getOrElse { error ->
                throw IllegalStateException("Failed to parse structured weather forecast", error)
            }.structure
        }

        edge(nodeStart forwardTo buildForecastPrompt)
        edge(buildForecastPrompt forwardTo requestStructuredForecast)
        edge(requestStructuredForecast forwardTo extractForecast)
        edge(extractForecast forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("structured-weather-forecast") {
            system(
                """
                You are a weather forecasting assistant.
                Produce a realistic but fictional forecast for the requested city and country.
                Return data that matches the requested structured schema.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = agentStrategy,
        agentConfig = agentConfig,
        installFeatures = installExtraFeatures,
    )
}
