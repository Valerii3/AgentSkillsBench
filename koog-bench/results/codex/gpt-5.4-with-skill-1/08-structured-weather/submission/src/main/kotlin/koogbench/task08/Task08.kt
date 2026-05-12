package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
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
    val structuredConfig = StructuredRequestConfig<WeatherForecast>(
        default = StructuredRequest.Manual(JsonStructure.createJsonStructure<WeatherForecast>()),
    )

    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("task08-structured-weather") {
        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "requestForecast",
            config = structuredConfig,
        )

        edge(nodeStart forwardTo requestForecast transformed(::renderForecastPrompt))
        edge(requestForecast forwardTo nodeFinish transformed { result ->
            extractStructuredForecast(result.getOrThrow())
        })
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("task08-weather-forecast") {
                system(
                    """
                    You generate realistic weather forecasts for a requested city and country.
                    Always answer with the WeatherForecast schema only.
                    Use integer Celsius temperatures.
                    Use precipitation as an integer percentage from 0 to 100 when known, otherwise null.
                    Use approximate coordinates for the requested city.
                    Pollution must be exactly one of: None, Low, Medium, High.
                    """.trimIndent()
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 1,
        ),
        strategy = weatherStrategy,
        installFeatures = installExtraFeatures,
    )
}

private fun renderForecastPrompt(request: WeatherForecastRequest): String =
    """
    Create a weather forecast for this location:
    city: ${request.city}
    country: ${request.country}

    Return only the structured WeatherForecast result.
    Provide plausible current conditions, approximate latitude/longitude, and a pollution level.
    """.trimIndent()

private fun extractStructuredForecast(response: Any): WeatherForecast {
    val getter = response.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 && (method.name == "getStructure" || method.name == "getData")
    } ?: error("Structured response getter not found on ${response.javaClass.name}")

    return getter.invoke(response) as? WeatherForecast
        ?: error("Structured response did not contain a WeatherForecast")
}
