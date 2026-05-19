package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import kotlinx.serialization.Serializable

@Serializable
private data class PositiveToneAnalyzerArgs(val text: String)

@Serializable
private data class NegativeToneAnalyzerArgs(val text: String)

@Serializable
private data class NeutralToneAnalyzerArgs(val text: String)

private object PositiveToneAnalyzer : SimpleTool<PositiveToneAnalyzerArgs>(
    PositiveToneAnalyzerArgs.serializer(),
    "positive_tone_analyzer",
    "Analyzes whether the text has a positive tone.",
) {
    override suspend fun execute(args: PositiveToneAnalyzerArgs): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<NegativeToneAnalyzerArgs>(
    NegativeToneAnalyzerArgs.serializer(),
    "negative_tone_analyzer",
    "Analyzes whether the text has a negative tone.",
) {
    override suspend fun execute(args: NegativeToneAnalyzerArgs): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<NeutralToneAnalyzerArgs>(
    NeutralToneAnalyzerArgs.serializer(),
    "neutral_tone_analyzer",
    "Analyzes whether the text has a neutral tone.",
) {
    override suspend fun execute(args: NeutralToneAnalyzerArgs): String = "The text has a neutral tone."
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

    val strategy = strategy<String, String>("tone-analyzer") {
        val callLLM by nodeLLMRequest()
        val executeTool by nodeExecuteTool()
        val sendToolResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo callLLM)
        edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
        edge(callLLM forwardTo executeTool onToolCall { true })
        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToolResult forwardTo executeTool onToolCall { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = """
            Analyze the sentiment of the input text.
            Call exactly one tool whose name matches the tone of the text.
            Return only the tool's verdict.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
