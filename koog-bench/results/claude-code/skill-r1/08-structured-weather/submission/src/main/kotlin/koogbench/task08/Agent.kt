package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.node.StructuredOutputLLMNode
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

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
    return GraphAIAgent<WeatherForecastRequest, WeatherForecast> {
        installExtraFeatures()

        graph {
            node(
                "forecast",
                StructuredOutputLLMNode(
                    executor = executor,
                    outputType = WeatherForecast::class,
                    prompt = { request: WeatherForecastRequest ->
                        "Provide a weather forecast for ${request.city}, ${request.country}. " +
                        "Return: temperature (int celsius), conditions (string), " +
                        "precipitation (int or null), latLon (object with lat and lon as doubles), " +
                        "pollution (enum: None, Low, Medium, High)."
                    }
                )
            )
        }
    }
}
