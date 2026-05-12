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
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private class ToneTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use when the user's text has a positive tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use when the user's text has a negative tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use when the user's text has a neutral tone.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toneStrategy = strategy<String, String>("tone-analyzer") {
        val requestToneTool by nodeLLMRequest(name = "requestToneTool", allowToolCalls = true)
        val executeToneTool by nodeExecuteTool(name = "executeToneTool")
        val sendToolResult by nodeLLMSendToolResult(name = "sendToolResult")

        edge(nodeStart forwardTo requestToneTool)
        edge(requestToneTool forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo executeToneTool onToolCall { true })
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneStrategy,
        toolRegistry = ToolRegistry { tools(ToneTools()) },
        systemPrompt =
            """
            You analyze the tone of the user's text.
            Decide whether the tone is positive, negative, or neutral.
            You must call exactly one of these tools first:
            - positive_tone_analyzer
            - negative_tone_analyzer
            - neutral_tone_analyzer
            Pass the full user text as the `text` argument.
            After receiving the tool result, answer with one short natural-language sentence that states the detected tone.
            """.trimIndent(),
        maxIterations = 4,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
