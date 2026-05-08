package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.Graph
import ai.koog.agents.core.nodes.llm.structured.StructuredOutputLLMNode
import ai.koog.agents.core.nodes.llm.structured.StructuredOutputNodeOptions
import ai.koog.prompt.executor.model.PromptExecutor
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
    val graph = Graph<WeatherForecastRequest, WeatherForecast>()

    val weatherNode = StructuredOutputLLMNode(
        id = "weather_forecast",
        schema = WeatherForecast::class,
        options = StructuredOutputNodeOptions(
            systemPrompt = "You are a weather forecast agent. Provide accurate weather forecasts for the requested location.",
            executor = executor,
        ),
    )

    graph.addNode(weatherNode)
    graph.setStart(weatherNode.id)
    graph.setEnd(weatherNode.id)

    graph.mapNodeInput(weatherNode.id) { request: WeatherForecastRequest ->
        "Provide a weather forecast for ${request.city}, ${request.country}. " +
                "Return temperature in Celsius, conditions, precipitation in mm (or null if none), " +
                "latitude/longitude coordinates, and pollution level."
    }

    return GraphAIAgent(
        id = "weather_forecast_agent",
        graph = graph,
    ).also { agent ->
        agent.features(installExtraFeatures)
    }
}
