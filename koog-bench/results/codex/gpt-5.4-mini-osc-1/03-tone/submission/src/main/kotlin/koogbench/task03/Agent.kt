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

@LLMDescription("Tone analysis tools.")
class ToneAnalyzerTools : ToolSet {
    @Tool
    @LLMDescription("Returns the verdict for positive text.")
    fun positive_tone_analyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = verdict("positive")

    @Tool
    @LLMDescription("Returns the verdict for negative text.")
    fun negative_tone_analyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = verdict("negative")

    @Tool
    @LLMDescription("Returns the verdict for neutral text.")
    fun neutral_tone_analyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = verdict("neutral")

    private fun verdict(tone: String): String = "The text has a $tone tone."
}

private const val TONE_SYSTEM_PROMPT = """
You analyze the tone of the user's text.
You must classify the text by calling exactly one tool and never answer directly.
Call exactly one tool:
- positive_tone_analyzer for positive text
- negative_tone_analyzer for negative text
- neutral_tone_analyzer for neutral text

After a tool result is available, return it exactly and do not add any extra text.
""".trimIndent()

private val toneStrategy = strategy<String, String>("tone-analysis") {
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalyzerTools().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TONE_SYSTEM_PROMPT,
        strategy = toneStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
