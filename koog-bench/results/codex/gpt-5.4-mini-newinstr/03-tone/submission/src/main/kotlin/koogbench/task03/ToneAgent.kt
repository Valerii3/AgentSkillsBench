package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequestOnlyCallingTools
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for analyzing the tone of short text snippets.")
class ToneAnalysisTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Returns a short message stating that the text has a positive tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Returns a short message stating that the text has a negative tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Returns a short message stating that the text has a neutral tone.")
    fun neutralToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalysisTools())
    }

    val strategy = strategy<String, String>("tone-analysis") {
        val requestTone by nodeLLMRequestOnlyCallingTools("requestTone")
        val executeToneTool by nodeExecuteTool("executeToneTool")
        val sendToneToolResult by nodeLLMSendToolResult("sendToneToolResult")

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
        edge(requestTone forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo sendToneToolResult)
        edge(sendToneToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToneToolResult forwardTo executeToneTool onToolCall { true })
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .systemPrompt(
            """
            You analyze the tone of short user text.
            Choose exactly one tool: positive_tone_analyzer, negative_tone_analyzer, or neutral_tone_analyzer.
            Call the tool that best matches the user's text, then answer with one short natural-language sentence that includes the detected tone.
            """.trimIndent(),
        )
        .graphStrategy(strategy)
        .toolRegistry(toolRegistry)
        .install(installExtraFeatures)
        .build()
}
