package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.dsl.builder.AIAgentEdgeBuilderIntermediate
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.utils.None
import ai.koog.agents.core.utils.Some
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable

@Serializable
data class Args(val text: String)

class PositiveToneTool : SimpleTool<Args>(
    Args.serializer(),
    "positive_tone_analyzer",
    "Analyzes whether text has a positive tone",
) {
    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

class NegativeToneTool : SimpleTool<Args>(
    Args.serializer(),
    "negative_tone_analyzer",
    "Analyzes whether text has a negative tone",
) {
    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

class NeutralToneTool : SimpleTool<Args>(
    Args.serializer(),
    "neutral_tone_analyzer",
    "Analyzes whether text has a neutral tone",
) {
    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        add(PositiveToneTool())
        add(NegativeToneTool())
        add(NeutralToneTool())
    }

    val graphStrategy = strategy<String, String>(
        name = "tone_strategy",
        toolSelectionStrategy = ToolSelectionStrategy.ALL,
    ) {
        val request by nodeLLMRequest("request")
        val execute by nodeExecuteTool("execute_tool")
        val send by nodeLLMSendToolResult("send_tool_result")

        then(nodeStart, request)

        edge(
            AIAgentEdgeBuilderIntermediate(request, execute) { _, output, _ ->
                when (output) {
                    is Message.Tool.Call -> Some(output)
                    else -> None
                }
            },
        )

        then(execute, send)

        edge(
            AIAgentEdgeBuilderIntermediate(send, nodeFinish) { _, output, _ ->
                Some(output.content)
            },
        )
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(
            "You are a tone analyzer. Always call exactly one tone analyzer tool based on the user's text, " +
                "then respond with the tool result verbatim.",
        )
        .toolRegistry(toolRegistry)
        .graphStrategy(graphStrategy)
        .install(installExtraFeatures)
        .build()
}
