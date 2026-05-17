package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Structured weather forecast for a requested city and country.")
data class WeatherForecast(
    @property:LLMDescription("Temperature in Celsius.")
    val temperature: Int,
    @property:LLMDescription("General weather conditions such as sunny, cloudy, or rainy.")
    val conditions: String = "sunny",
    @property:LLMDescription("Chance of precipitation in percentage, or null if unavailable.")
    val precipitation: Int?,
    @property:LLMDescription("Approximate latitude and longitude for the location.")
    val latLon: LatLon,
    @property:LLMDescription("Air pollution level for the location.")
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    data class LatLon(
        @property:LLMDescription("Latitude of the location.")
        val lat: Double,
        @property:LLMDescription("Longitude of the location.")
        val lon: Double,
    )

    @Serializable
    @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}

data class WeatherForecastRequest(val city: String, val country: String)

private val weatherModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "structured-weather-forecast",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Schema.JSON.Standard,
    ),
    contextLength = 32_768,
)

private fun WeatherForecastRequest.toPrompt(): String =
    """
    Provide a fictional but realistic weather forecast for $city, $country.
    Return a structured forecast with:
    - temperature in Celsius
    - conditions as a short description
    - precipitation as an integer percentage or null
    - latLon as approximate coordinates for the location
    - pollution as one of None, Low, Medium, High
    """.trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val strategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val preparePrompt by node<WeatherForecastRequest, String> { request ->
            request.toPrompt()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            fixingParser = StructureFixingParser(
                model = weatherModel,
                retries = 2,
            )
        )

        val extractForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast> { result ->
            result.getOrThrow().data
        }

        edge(nodeStart forwardTo preparePrompt)
        edge(preparePrompt forwardTo requestForecast)
        edge(requestForecast forwardTo extractForecast)
        edge(extractForecast forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = weatherModel,
        strategy = strategy,
    ) {
        installExtraFeatures()
    }
}
