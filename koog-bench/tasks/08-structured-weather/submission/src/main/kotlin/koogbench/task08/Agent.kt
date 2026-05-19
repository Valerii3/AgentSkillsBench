package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.builder.graphBuilder
import ai.koog.agents.core.node.llm.LLMNode
import ai.koog.agents.core.node.llm.LLMNodeConfig
import ai.koog.agents.core.node.llm.LLMNodeOutput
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
    val graph = graphBuilder<WeatherForecastRequest, WeatherForecast> {
        node("forecast_node") {
            LLMNode(
                config = LLMNodeConfig(
                    executor = executor,
                    prompt = { input ->
                        """You are a weather forecast agent. Based on the location provided,
                        |return a structured weather forecast.
                        |
                        |Location: ${input.city}, ${input.country}
                        |
                        |Provide a weather forecast with:
                        |- temperature (in Celsius, as an integer)
                        |- conditions (sunny, cloudy, rainy, snowy, etc.)
                        |- precipitation (in mm, can be null)
                        |- latitude and longitude coordinates
                        |- air pollution level (None, Low, Medium, or High)
                        |
                        |Return the forecast as a JSON object matching the WeatherForecast schema."""
                            .trimMargin()
                    },
                    outputSchema = WeatherForecast::class,
                ),
                transform = { output ->
                    (output as? LLMNodeOutput.Structured<*>)?.value as? WeatherForecast
                        ?: throw IllegalStateException("Expected structured output")
                },
            )
        }

        entrypoint("forecast_node")
    }

    return GraphAIAgent(graph).apply {
        installExtraFeatures()
    }
}
