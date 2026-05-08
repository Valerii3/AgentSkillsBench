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
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLMCapability

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalyzerTools())
    }

    // Create a default model - the executor is configured with the actual client
    val defaultModel = LLModel(
        provider = LLMProvider.OpenRouter,
        id = "openrouter/auto",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Temperature,
            LLMCapability.Tools
        ),
        contextLength = 128_000L
    )

    val agent = AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a tone analyzer. Analyze the tone of the provided text.
            Determine whether the text has a positive, negative, or neutral tone.
            Call the appropriate tone-analysis tool based on your analysis.
            Return the result from the tool as your final answer.
        """.trimIndent(),
        maxIterations = 5
    ) {
        installExtraFeatures()
    }

    return agent
}

@LLMDescription("Tools for analyzing text tone")
class ToneAnalyzerTools : ToolSet {

    @Tool
    @LLMDescription("Analyzes text as having a positive tone")
    fun positive_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a positive tone."
    }

    @Tool
    @LLMDescription("Analyzes text as having a negative tone")
    fun negative_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a negative tone."
    }

    @Tool
    @LLMDescription("Analyzes text as having a neutral tone")
    fun neutral_tone_analyzer(
        @LLMDescription("The text to analyze") text: String
    ): String {
        return "The text has a neutral tone."
    }
}
