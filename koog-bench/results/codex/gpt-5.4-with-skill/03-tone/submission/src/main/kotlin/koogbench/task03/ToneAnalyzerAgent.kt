package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a tone analyzer.
Decide whether the user's text has a positive, negative, or neutral tone.

You must call exactly one tone-analysis tool before giving the final answer:
- positive_tone_analyzer
- negative_tone_analyzer
- neutral_tone_analyzer

If the text is mixed, unclear, or mostly factual, choose neutral_tone_analyzer.
After the tool returns, answer with one short natural-language sentence that includes the detected tone.
Do not skip the tool call and do not call more than one tone-analysis tool.
"""

@LLMDescription("Tools for detecting whether text is positive, negative, or neutral in tone.")
class ToneAnalyzerTools : ToolSet {

    @Tool
    @LLMDescription(
        "Use this when the text sounds happy, appreciative, optimistic, enthusiastic, or otherwise positive.",
    )
    fun positive_tone_analyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool
    @LLMDescription(
        "Use this when the text sounds unhappy, critical, angry, frustrated, pessimistic, or otherwise negative.",
    )
    fun negative_tone_analyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool
    @LLMDescription(
        "Use this when the text is factual, balanced, mixed, emotionally flat, or otherwise neutral.",
    )
    fun neutral_tone_analyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

private val toneToolRegistry = ToolRegistry {
    tools(ToneAnalyzerTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toneToolRegistry,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        maxIterations = 6,
    ) {
        installExtraFeatures(this as GraphAIAgent.FeatureContext)
    }
