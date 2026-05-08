package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.GraphBuilder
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
    val agent = GraphAIAgent.create(
        input = WeatherForecastRequest::class,
        output = WeatherForecast::class,
    ) { graph ->
        graph.llmNode("forecast") {
            input(WeatherForecastRequest::class) { request ->
                prompt {
                    """
                    Provide a weather forecast for ${request.city}, ${request.country}.
                    Return the forecast as a structured JSON object with the following fields:
                    - temperature: integer (in Celsius)
                    - conditions: string (weather conditions, default "sunny")
                    - precipitation: integer or null (mm of expected rain, null if no rain)
                    - latLon: object with lat and lon fields (latitude and longitude as doubles)
                    - pollution: enum string (None, Low, Medium, or High)
                    """.trimIndent()
                }
            }
            output(WeatherForecast::class)
            executor(executor)
        }
    }

    agent.installExtraFeatures()
    return agent
}
