package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = executor.models().firstOrNull() ?: OpenAIModels.Chat.GPT4oMini

    val tools = ToolRegistry(
        listOf(
            PositiveToneAnalyzer,
            NegativeToneAnalyzer,
            NeutralToneAnalyzer,
        ),
    )

    return AIAgent.builder()
        .promptExecutor(executor)
        .toolRegistry(tools)
        .llmModel(model)
        .systemPrompt(
            """
            Analyze the tone of the user's text and choose exactly one tool:
            - positive_tone_analyzer for positive tone
            - negative_tone_analyzer for negative tone
            - neutral_tone_analyzer for neutral tone

            Use a tool call for the classification, then return the tool result verbatim as the final answer.
            """.trimIndent(),
        )
        .maxIterations(3)
        .graphStrategy(
            strategy("tone-analyzer") {
                val toolCall by nodeLLMRequest("tone-classify").transform { response ->
                    response as? Message.Tool.Call
                        ?: error("Expected the LLM to return a tool call")
                }
                val execute by nodeExecuteTool("tone-execute")
                val send by nodeLLMSendToolResult("tone-send-result")

                edge(nodeStart, toolCall)
                edge(toolCall, execute)
                edge(execute, send)
                edge(send, nodeFinish)
            },
        )
        .install(installExtraFeatures)
        .build()
}

private object PositiveToneAnalyzer : SimpleTool<PositiveToneAnalyzer.Args>(
    Args.serializer(),
    "positive_tone_analyzer",
    "Analyzes whether the text has a positive tone.",
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<NegativeToneAnalyzer.Args>(
    Args.serializer(),
    "negative_tone_analyzer",
    "Analyzes whether the text has a negative tone.",
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<NeutralToneAnalyzer.Args>(
    Args.serializer(),
    "neutral_tone_analyzer",
    "Analyzes whether the text has a neutral tone.",
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}
