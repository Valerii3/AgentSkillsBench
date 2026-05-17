package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.structure.StructuredResponse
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
        val buildPrompt by node<WeatherForecastRequest, String>("build_weather_prompt") { request ->
            buildString {
                append("Provide a realistic weather forecast for ")
                append(request.city)
                append(", ")
                append(request.country)
                append(". Return a structured forecast only.")
            }
        }

        val requestForecast by nodeLLMRequestStructured<WeatherForecast>(
            name = "request_weather_forecast",
        )

        val extractForecast by node<Result<StructuredResponse<WeatherForecast>>, WeatherForecast>(
            "extract_weather_forecast"
        ) { result ->
            result.getOrThrow().data
        }

        edge(nodeStart forwardTo buildPrompt)
        edge(buildPrompt forwardTo requestForecast)
        edge(requestForecast forwardTo extractForecast)
        edge(extractForecast forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("structured-weather-forecast") {
            system("You are a weather forecasting assistant. Produce plausible, structured forecasts.")
        },
        model = resolveModel(executor),
        maxAgentIterations = 2,
    )

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = ToolRegistry.EMPTY,
        strategy = agentStrategy,
        agentConfig = agentConfig,
    ) {
        installExtraFeatures()
    }
}

private fun resolveModel(executor: PromptExecutor): LLModel {
    val reflectedModel = sequenceOf("getModel", "model", "getLlmModel", "llmModel", "getDefaultModel", "defaultModel")
        .mapNotNull { methodName ->
            executor.javaClass.methods.firstOrNull { method ->
                method.name == methodName && method.parameterCount == 0
            }?.let { method ->
                runCatching { method.invoke(executor) as? LLModel }.getOrNull()
            }
        }
        .firstOrNull()

    if (reflectedModel != null) {
        return reflectedModel
    }

    return LLModel(
        provider = LLMProvider.OpenAI,
        id = "gpt-4o-mini",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Schema.JSON.Standard,
            LLMCapability.Temperature,
        ),
        contextLength = 128_000L,
        maxOutputTokens = 16_384L,
    )
}
