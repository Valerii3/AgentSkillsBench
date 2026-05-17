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
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tone analysis tools. Exactly one tool must be called for each input text.")
class ToneAnalyzerTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use this when the text has a positive tone.")
    fun analyzePositiveTone(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use this when the text has a negative tone.")
    fun analyzeNegativeTone(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use this when the text has a neutral tone.")
    fun analyzeNeutralTone(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toneStrategy = strategy<String, String>("tone-analyzer-strategy") {
        val requestTone by nodeLLMRequest()
        val executeTool by nodeExecuteTool()
        val sendToolResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo executeTool onToolCall { true })
        edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo executeTool onToolCall { true })
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = toneStrategy,
        systemPrompt = """
            You analyze the tone of a single user-provided text.
            Decide whether the tone is positive, negative, or neutral.
            Before answering, call exactly one tool:
            - positive_tone_analyzer for positive tone
            - negative_tone_analyzer for negative tone
            - neutral_tone_analyzer for neutral tone
            
            Pass the full user text as the tool argument named text.
            After the tool returns, answer in one short natural sentence that states the detected tone.
            Do not mention multiple tones. Do not skip the tool call.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tools(ToneAnalyzerTools())
        },
    ) {
        installExtraFeatures()
    }
}
