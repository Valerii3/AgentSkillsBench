@file:OptIn(ExperimentalStdlibApi::class)

package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import kotlinx.serialization.Serializable
import kotlin.reflect.typeOf

private const val POSITIVE_TONE = "positive"
private const val NEGATIVE_TONE = "negative"
private const val NEUTRAL_TONE = "neutral"

@Serializable
private data class ToneArgs(
    @property:LLMDescription("Text that should be classified by tone.")
    val text: String,
)

private class ToneAnalyzerTool(
    private val tone: String,
    name: String,
    description: String,
) : SimpleTool<ToneArgs>(
    ToneArgs.serializer(),
    name = name,
    description = description,
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a $tone tone."
}

private val positiveToneAnalyzer = ToneAnalyzerTool(
    tone = POSITIVE_TONE,
    name = "positive_tone_analyzer",
    description = "Use when the text is optimistic, approving, happy, or otherwise positive.",
)

private val negativeToneAnalyzer = ToneAnalyzerTool(
    tone = NEGATIVE_TONE,
    name = "negative_tone_analyzer",
    description = "Use when the text is critical, unhappy, hostile, or otherwise negative.",
)

private val neutralToneAnalyzer = ToneAnalyzerTool(
    tone = NEUTRAL_TONE,
    name = "neutral_tone_analyzer",
    description = "Use when the text is factual, balanced, mixed, or otherwise neutral.",
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry.builder()
        .tool(positiveToneAnalyzer)
        .tool(negativeToneAnalyzer)
        .tool(neutralToneAnalyzer)
        .build()

    val strategy = strategy<String, String>("tone_analyzer_strategy") {
        val requestTone by nodeLLMRequest("request_tone")
        val executeTool by nodeExecuteTool("execute_tone_tool")
        val sendToolResult by nodeLLMSendToolResult("send_tone_tool_result")

        edge(nodeStart.forwardTo(requestTone))

        edge(requestTone.forwardTo(executeTool).onToolCall(positiveToneAnalyzer))
        edge(requestTone.forwardTo(executeTool).onToolCall(negativeToneAnalyzer))
        edge(requestTone.forwardTo(executeTool).onToolCall(neutralToneAnalyzer))
        edge(requestTone.forwardTo(nodeFinish).onAssistantMessage { true })

        edge(executeTool.forwardTo(sendToolResult))
        edge(sendToolResult.forwardTo(nodeFinish).onAssistantMessage { true })
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("tone-analyzer-system-prompt") {
            system(
                """
                You are a tone classifier.
                You must call exactly one available tone analyzer tool for the user's text.
                Choose the single best match among positive, negative, and neutral.
                Do not answer directly before calling a tool.
                After receiving the tool result, reply with that exact result and nothing else.
                """.trimIndent()
            )
        },
        model = resolveModel(executor),
        maxAgentIterations = 4,
    )

    return GraphAIAgent(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun resolveModel(executor: PromptExecutor): LLModel =
    executor.models().firstOrNull()
        ?: LLModel(
            provider = LLMProvider.OpenAI,
            id = "mock-tone-model",
            capabilities = listOf(LLMCapability.Completion, LLMCapability.Tools),
        )
