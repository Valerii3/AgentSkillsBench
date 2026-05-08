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
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tone analysis tools that classify short texts as positive, negative, or neutral.")
class ToneAnalysisToolSet : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Analyzes the supplied text and returns a result indicating a positive tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Analyzes the supplied text and returns a result indicating a negative tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Analyzes the supplied text and returns a result indicating a neutral tone.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

private fun createToneToolRegistry(): ToolRegistry =
    ToolRegistry {
        tools(ToneAnalysisToolSet().asTools())
    }

private val toneStrategy = strategy<String, String>("tone_analysis") {
    val requestTone by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestTone)
    edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
    edge(requestTone forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
}

private val toneSystemPrompt = """
You analyze a short user text and determine whether its tone is positive, negative, or neutral.
You must call exactly one matching tool:
- positive_tone_analyzer for positive tone
- negative_tone_analyzer for negative tone
- neutral_tone_analyzer for neutral tone

After the tool returns, answer in one short natural language sentence that clearly states the tone.
If the tone is mixed or unclear, choose neutral.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneStrategy,
        toolRegistry = createToneToolRegistry(),
        systemPrompt = toneSystemPrompt,
        temperature = 0.0,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
