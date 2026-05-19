package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.tools.core.Tool
import ai.koog.tools.core.ToolRegistry

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry()

    // Register tone analyzer tools
    toolRegistry.register(PositiveToneAnalyzer())
    toolRegistry.register(NegativeToneAnalyzer())
    toolRegistry.register(NeutralToneAnalyzer())

    // Create and configure the graph-based agent
    val agent = GraphAIAgent<String, String>(executor, toolRegistry)
    agent.features.apply(installExtraFeatures)
    return agent
}

private class PositiveToneAnalyzer : Tool {
    override val name = "positive_tone_analyzer"
    override val description = "Analyzes text for positive tone"
    override val parameters = mapOf(
        "text" to mapOf(
            "type" to "string",
            "description" to "The text to analyze"
        )
    )

    override suspend fun invoke(params: Map<String, Any?>): String {
        return "The text has a positive tone."
    }
}

private class NegativeToneAnalyzer : Tool {
    override val name = "negative_tone_analyzer"
    override val description = "Analyzes text for negative tone"
    override val parameters = mapOf(
        "text" to mapOf(
            "type" to "string",
            "description" to "The text to analyze"
        )
    )

    override suspend fun invoke(params: Map<String, Any?>): String {
        return "The text has a negative tone."
    }
}

private class NeutralToneAnalyzer : Tool {
    override val name = "neutral_tone_analyzer"
    override val description = "Analyzes text for neutral tone"
    override val parameters = mapOf(
        "text" to mapOf(
            "type" to "string",
            "description" to "The text to analyze"
        )
    )

    override suspend fun invoke(params: Map<String, Any?>): String {
        return "The text has a neutral tone."
    }
}
