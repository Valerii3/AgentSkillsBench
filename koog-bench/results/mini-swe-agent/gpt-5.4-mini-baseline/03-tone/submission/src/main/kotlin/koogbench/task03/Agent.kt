package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.graph.strategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor

private data class Args(val text: String)

private fun toneTool(name: String, tone: String): SimpleTool<Args> =
    SimpleTool(
        name = name,
        description = "Analyze text tone as $tone.",
        argsClass = Args::class,
    ) { _ ->
        "The text has a $tone tone."
    }

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val registry = ToolRegistry(
        toneTool("positive_tone_analyzer", "positive"),
        toneTool("negative_tone_analyzer", "negative"),
        toneTool("neutral_tone_analyzer", "neutral"),
    )

    return AIAgent(
        executor = executor,
        toolRegistry = registry,
        strategy = strategy {
            nodeLLMRequest()
            nodeExecuteTool()
            nodeLLMSendToolResult()
        },
        installExtraFeatures = installExtraFeatures,
    )
}
