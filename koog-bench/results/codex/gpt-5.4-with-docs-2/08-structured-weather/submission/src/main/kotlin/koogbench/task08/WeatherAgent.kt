package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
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
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val buildPrompt by node<WeatherForecastRequest, String>("build-prompt") { request ->
            """
            Provide a realistic but fictional weather forecast for ${request.city}, ${request.country}.
            Return a single WeatherForecast object with:
            - temperature in Celsius as an integer
            - conditions as a short plain-language description
            - precipitation as a percentage from 0 to 100, or null when not applicable
            - latLon using plausible coordinates for the requested location
            - pollution as one of None, Low, Medium, High
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(name = "request-forecast")

        val extractForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>("extract-forecast") { result ->
            result.getOrElse { error("Failed to generate structured weather forecast: ${it.message}") }.data
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge(requestForecast forwardTo extractForecast)
        edge(extractForecast forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = weatherStrategy,
        toolRegistry = ToolRegistry {},
        systemPrompt =
            """
            You are a weather assistant.
            Respond only with data that matches the requested WeatherForecast schema.
            Use realistic but fictional values and do not add explanations.
            """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4o,
    ) {
        installExtraFeatures()
    }
}
