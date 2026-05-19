package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.node.LLMNode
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    return GraphAIAgent.builder<WeatherForecastRequest, WeatherForecast>()
        .defineGraph { input ->
            val request = input as WeatherForecastRequest
            val prompt = """
                Provide a weather forecast for ${request.city}, ${request.country}.
                Return a JSON object with the following structure:
                {
                    "temperature": <integer temperature in Celsius>,
                    "conditions": "<weather conditions like sunny, cloudy, rainy>",
                    "precipitation": <nullable integer percentage chance>,
                    "latLon": {
                        "lat": <latitude as double>,
                        "lon": <longitude as double>
                    },
                    "pollution": "<one of: None, Low, Medium, High>"
                }

                Be realistic and return valid data for the given location.
            """.trimIndent()

            LLMNode.structured<WeatherForecast>(
                executor,
                prompt,
                WeatherForecast::class,
            ).execute(input)
        }
        .features(installExtraFeatures)
        .build()
}
