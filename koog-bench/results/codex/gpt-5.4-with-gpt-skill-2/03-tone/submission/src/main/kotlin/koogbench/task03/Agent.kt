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
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private const val SYSTEM_PROMPT = """
You analyze the tone of exactly one user text.
You must choose exactly one of the available tone analyzer tools:
- positive_tone_analyzer for clearly positive sentiment
- negative_tone_analyzer for clearly negative sentiment
- neutral_tone_analyzer for factual, balanced, or mixed sentiment

Always call exactly one tool before answering.
Pass the user's full input as the tool argument named text.
After the tool returns, reply with exactly the tool result and nothing else.
"""

@Serializable
data class ToneArgs(
    @property:LLMDescription("The text whose tone should be analyzed.")
    val text: String,
)

private object PositiveToneAnalyzer : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "positive_tone_analyzer",
    description = "Use this when the text is positive, upbeat, praising, optimistic, or approving.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "negative_tone_analyzer",
    description = "Use this when the text is negative, critical, upset, pessimistic, or disapproving.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "neutral_tone_analyzer",
    description = "Use this when the text is neutral, factual, balanced, or does not clearly express positive or negative sentiment.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a neutral tone."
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

    val toneStrategy = strategy<String, String>("tone_analyzer") {
        val requestTone by nodeLLMRequest()
        val executeToneTool by nodeExecuteTool()
        val sendToneResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
        edge(requestTone forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo sendToneResult)
        edge(sendToneResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToneResult forwardTo executeToneTool onToolCall { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneStrategy,
        toolRegistry = toolRegistry,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
