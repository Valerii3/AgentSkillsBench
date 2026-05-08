package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.builder.graph
import ai.koog.agents.core.strategy.Strategy
import ai.koog.agents.features.toolCalling.feature.ToolCalling
import ai.koog.agents.features.toolCalling.tool.Tool
import ai.koog.agents.features.toolCalling.tool.ToolParam
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = listOf(
        Tool(
            name = "positive_tone_analyzer",
            description = "Analyzes if text has positive tone",
            params = listOf(ToolParam(name = "text", description = "Text to analyze"))
        ),
        Tool(
            name = "negative_tone_analyzer",
            description = "Analyzes if text has negative tone",
            params = listOf(ToolParam(name = "text", description = "Text to analyze"))
        ),
        Tool(
            name = "neutral_tone_analyzer",
            description = "Analyzes if text has neutral tone",
            params = listOf(ToolParam(name = "text", description = "Text to analyze"))
        )
    )

    val systemPrompt = """
        You are a tone analyzer. Analyze the sentiment of the provided text and classify it as positive, negative, or neutral.

        Use the appropriate tool:
        - positive_tone_analyzer: for positive sentiment (happy, cheerful, optimistic)
        - negative_tone_analyzer: for negative sentiment (sad, angry, frustrated)
        - neutral_tone_analyzer: for neutral sentiment (factual, objective)

        Always call the tool and return its result.
    """.trimIndent()

    val strategy = Strategy.toolCalling(systemPrompt, tools, executor)

    val graphBuilder = graph {
        node("analyze") {
            this.strategy = strategy
        }
    }

    return GraphAIAgent.build(
        graph = graphBuilder.build(),
        entryPoint = "analyze"
    ) {
        features {
            install(ToolCalling) {
                tool("positive_tone_analyzer") { _ ->
                    "The text has a positive tone."
                }
                tool("negative_tone_analyzer") { _ ->
                    "The text has a negative tone."
                }
                tool("neutral_tone_analyzer") { _ ->
                    "The text has a neutral tone."
                }
            }
            installExtraFeatures()
        }
    }
}
