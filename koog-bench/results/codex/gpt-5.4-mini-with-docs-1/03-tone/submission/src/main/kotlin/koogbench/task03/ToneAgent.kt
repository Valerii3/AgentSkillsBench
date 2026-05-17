package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for tone analysis.")
object ToneAnalysisTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Analyzes text and returns a positive tone result.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Analyzes text and returns a negative tone result.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Analyzes text and returns a neutral tone result.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String
    ): String = "The text has a neutral tone."
}

private const val TONE_SYSTEM_PROMPT = """
You are a tone analysis assistant.
Classify the user's text as positive, negative, or neutral.
You must call exactly one matching tone-analysis tool before answering.
After the tool result is returned, respond with one short natural language sentence that states the detected tone.
Keep the final answer brief and make sure it reflects the tool result.
""".trimIndent()

private fun toneStrategy() = strategy<String, String>("tone-analyzer") {
    val requestTone by nodeLLMRequest("requestTone", allowToolCalls = true)
    val executeToneTool by nodeExecuteTool("executeToneTool")
    val sendToneResult by nodeLLMSendToolResult("sendToneResult")

    edge(nodeStart forwardTo requestTone)
    edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
    edge(requestTone forwardTo executeToneTool onToolCall { true })
    edge(executeToneTool forwardTo sendToneResult)
    edge(sendToneResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToneResult forwardTo executeToneTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalysisTools)
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = TONE_SYSTEM_PROMPT,
        strategy = toneStrategy(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
