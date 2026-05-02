package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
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

private val weatherStructure = JsonStructure.create(
    "WeatherForecast",
    WeatherForecast.serializer(),
)

private val weatherStructuredConfig = StructuredRequestConfig(
    StructuredRequest.Native(weatherStructure),
)

private val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("weather-forecast") {
    val prepareRequest by node<WeatherForecastRequest, String>("prepareRequest") { _, input ->
        "Provide a concise weather forecast for ${input.city}, ${input.country}."
    }

    val getStructuredForecast by nodeLLMRequestStructured<WeatherForecast>(
        "getStructuredForecast",
        weatherStructuredConfig,
    )

    edge(nodeStart forwardTo prepareRequest)
    edge(prepareRequest forwardTo getStructuredForecast)
    edge(getStructuredForecast forwardTo nodeFinish transformed { it.getOrThrow().data })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> =
    AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt("Return a structured weather forecast that matches the schema.")
        .graphStrategy(weatherStrategy)
        .install(installExtraFeatures)
        .build()
