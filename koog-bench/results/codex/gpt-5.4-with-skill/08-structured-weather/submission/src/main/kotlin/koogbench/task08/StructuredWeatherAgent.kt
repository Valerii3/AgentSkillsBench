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

private val weatherForecastStrategy = strategy<WeatherForecastRequest, WeatherForecast>(
    name = "structured-weather-forecast",
) {
    val nodeStructuredForecast by nodeLLMRequestStructured<WeatherForecast>(
        name = "structuredForecast",
    )

    edge(
        nodeStart forwardTo nodeStructuredForecast transformed { request ->
            buildForecastPrompt(request)
        },
    )

    edge(
        nodeStructuredForecast forwardTo nodeFinish
            onCondition { result -> result.isSuccess }
            transformed { result -> extractForecast(result) },
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("weather-forecast-agent") {
                system(
                    """
                    You are a weather forecaster.
                    Produce a plausible forecast for the requested city and country.
                    Return only structured WeatherForecast data with:
                    - integer Celsius temperature
                    - short textual conditions
                    - precipitation as integer millimeters or null
                    - approximate city latitude and longitude
                    - pollution as one of None, Low, Medium, High
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 4,
        ),
        strategy = weatherForecastStrategy,
        installFeatures = {
            installExtraFeatures(this as GraphAIAgent.FeatureContext)
        },
    )
}

private fun buildForecastPrompt(request: WeatherForecastRequest): String {
    return """
        Create a realistic weather forecast for ${request.city}, ${request.country}.
        Use the WeatherForecast schema exactly.
        Temperature must be an integer in Celsius.
        Conditions should be a short phrase such as sunny, cloudy, rainy, or snowy.
        Precipitation must be an integer number of millimeters or null when no measurable precipitation is expected.
        latLon must contain the city's approximate latitude and longitude.
        pollution must be exactly one of None, Low, Medium, or High.
    """.trimIndent()
}

private fun extractForecast(result: Result<*>): WeatherForecast {
    val response = result.getOrThrow()
    val getter = response.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 && (method.name == "getStructure" || method.name == "getData")
    } ?: error("Unsupported structured response type: ${response.javaClass.name}")

    return getter.invoke(response) as WeatherForecast
}
