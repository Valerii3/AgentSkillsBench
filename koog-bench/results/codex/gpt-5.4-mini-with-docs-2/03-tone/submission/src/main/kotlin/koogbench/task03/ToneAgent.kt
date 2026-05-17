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
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider

private val toneModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "tone-analyzer",
    capabilities = listOf(LLMCapability.Tools, LLMCapability.Completion),
    contextLength = 8_192L,
)

private const val toneSystemPrompt = """
You analyze the tone of the user's text.
Decide whether it is positive, negative, or neutral.
Call exactly one matching tone-analysis tool with the original user text.
Do not answer directly before using a tool.
After the tool result, reply with one short natural-language sentence that states the detected tone.
""".trimIndent()

@LLMDescription("Tools for tone analysis")
class ToneTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Analyzes text and reports a positive tone")
    fun positive_tone_analyzer(
        @LLMDescription("The text to analyze")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Analyzes text and reports a negative tone")
    fun negative_tone_analyzer(
        @LLMDescription("The text to analyze")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Analyzes text and reports a neutral tone")
    fun neutral_tone_analyzer(
        @LLMDescription("The text to analyze")
        text: String,
    ): String = "The text has a neutral tone."
}

private fun toneStrategy() = strategy<String, String>("tone_analysis") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = toneModel,
        systemPrompt = toneSystemPrompt,
        strategy = toneStrategy(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
