package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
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
    val agentStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather-forecast") {
        val renderRequest by node<WeatherForecastRequest, String> { request ->
            """
            Provide a realistic weather forecast for ${request.city}, ${request.country}.
            Return a structured result with:
            - temperature in whole degrees Celsius
            - conditions as a short lowercase weather description
            - precipitation as a percentage chance, or null if not applicable
            - latLon as the city's approximate latitude and longitude
            - pollution as one of None, Low, Medium, High
            """.trimIndent()
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "requestForecast",
            examples = listOf(
                WeatherForecast(
                    temperature = 18,
                    conditions = "partly cloudy",
                    precipitation = 20,
                    latLon = WeatherForecast.LatLon(52.3676, 4.9041),
                    pollution = WeatherForecast.Pollution.Low,
                ),
                WeatherForecast(
                    temperature = 31,
                    conditions = "hot",
                    precipitation = 5,
                    latLon = WeatherForecast.LatLon(25.2048, 55.2708),
                    pollution = WeatherForecast.Pollution.Medium,
                ),
            ),
        )

        edge(nodeStart forwardTo renderRequest)
        edge(renderRequest forwardTo requestForecast)
        edge(requestForecast forwardTo nodeFinish transformed { result ->
            result.getOrThrow().structure
        })
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = agentStrategy,
        agentConfig = AIAgentConfig(
            prompt = prompt("structured-weather-forecast") {
                system(
                    """
                    You are a weather forecasting assistant.
                    Produce only data that matches the requested weather schema.
                    """.trimIndent()
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 1,
        ),
        installFeatures = installExtraFeatures,
    )
}
