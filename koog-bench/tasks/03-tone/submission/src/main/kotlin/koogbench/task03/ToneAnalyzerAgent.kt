package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tone analysis tools")
class ToneAnalyzerTools : ToolSet {

    @Tool
    @LLMDescription("Analyze if text has a positive tone")
    fun positive_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a positive tone."
    }

    @Tool
    @LLMDescription("Analyze if text has a negative tone")
    fun negative_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a negative tone."
    }

    @Tool
    @LLMDescription("Analyze if text has a neutral tone")
    fun neutral_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a neutral tone."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalyzerTools())
    }

    val agent = AIAgent(
        promptExecutor = executor,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """You are a tone analysis assistant.

When given text, analyze whether the tone is positive, negative, or neutral.
Call the appropriate tone analyzer tool with the exact text provided.

Based on the tool result, provide a short natural language response that includes the detected tone.""",
        installFeatures = installExtraFeatures
    )

    return agent
}
