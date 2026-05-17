package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

data class WeatherForecastRequest(val city: String, val country: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val weatherStrategy = strategy<WeatherForecastRequest, WeatherForecast>("structured-weather") {
        val forecastNode by nodeLLMRequestStructured<WeatherForecast> { request: WeatherForecastRequest ->
            prompt("weather-forecast") {
                system(
                    """
                    You produce weather forecasts as structured data.
                    Return only values that match the WeatherForecast schema.
                    """.trimIndent(),
                )
                user(
                    """
                    Create a plausible forecast for the following location.
                    City: ${request.city}
                    Country: ${request.country}

                    Requirements:
                    - temperature must be an integer
                    - conditions should be a short plain-language phrase
                    - precipitation should be an integer percentage or null
                    - latLon must contain numeric latitude and longitude
                    - pollution must be exactly one of None, Low, Medium, High
                    """.trimIndent(),
                )
            }
        }

        edge(nodeStart forwardTo forecastNode)
        edge(forecastNode forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = weatherStrategy,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
