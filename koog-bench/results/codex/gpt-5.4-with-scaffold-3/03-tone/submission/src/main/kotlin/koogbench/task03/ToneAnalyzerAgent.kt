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

@LLMDescription(
    "Tone analysis tools. For every user message, call exactly one tool with the full text. " +
        "Choose the tool that matches the text tone, then use the tool result in the final answer."
)
class ToneAnalyzerTools : ToolSet {
    @Tool("positive_tone_analyzer")
    @LLMDescription("Use when the provided text has a positive, optimistic, warm, or approving tone.")
    fun analyzePositive(
        @LLMDescription("The full text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool("negative_tone_analyzer")
    @LLMDescription("Use when the provided text has a negative, critical, upset, or pessimistic tone.")
    fun analyzeNegative(
        @LLMDescription("The full text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool("neutral_tone_analyzer")
    @LLMDescription("Use when the provided text is neutral, factual, balanced, or emotionally flat.")
    fun analyzeNeutral(
        @LLMDescription("The full text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneAnalyzerTools().asTools())
}

private val toneStrategy = strategy<String, String>("tone-analyzer-strategy") {
    val requestToneAnalysis by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestToneAnalysis)
    edge(requestToneAnalysis forwardTo executeTool onToolCall { true })
    edge(requestToneAnalysis forwardTo nodeFinish onAssistantMessage { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneStrategy,
        toolRegistry = createToolRegistry(),
    ) {
        installExtraFeatures()
    }
