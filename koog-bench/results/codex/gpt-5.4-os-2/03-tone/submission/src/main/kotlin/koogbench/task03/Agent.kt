package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

@Serializable
data class Args(val text: String)

private object PositiveToneAnalyzer : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "positive_tone_analyzer",
    description = "Use this when the text is clearly positive, upbeat, appreciative, satisfied, or optimistic.",
) {
    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "negative_tone_analyzer",
    description = "Use this when the text is clearly negative, critical, angry, disappointed, or pessimistic.",
) {
    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "neutral_tone_analyzer",
    description = "Use this when the text is factual, balanced, informational, or emotionally neutral.",
) {
    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PositiveToneAnalyzer)
        tool(NegativeToneAnalyzer)
        tool(NeutralToneAnalyzer)
    }

    val toneStrategy = strategy<String, String>("tone-analyzer") {
        val requestToneTool by nodeLLMRequest()
        val executeToneTool by nodeExecuteTool()
        val sendToneToolResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestToneTool)
        edge(requestToneTool forwardTo executeToneTool onToolCall { true })
        edge(requestToneTool forwardTo nodeFinish onAssistantMessage { true })
        edge(executeToneTool forwardTo sendToneToolResult)
        edge(sendToneToolResult forwardTo executeToneTool onToolCall { true })
        edge(sendToneToolResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You classify the overall tone of a single input text.
            Always call exactly one tool before giving the final answer.
            Choose:
            - positive_tone_analyzer for positive, appreciative, enthusiastic, optimistic, or satisfied text.
            - negative_tone_analyzer for negative, critical, angry, disappointed, frustrated, or pessimistic text.
            - neutral_tone_analyzer for factual, balanced, informational, or emotionally flat text.
            Pass the original user text unchanged as the tool argument `text`.
            After the tool returns, respond with the tool result exactly and nothing else.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        strategy = toneStrategy,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
