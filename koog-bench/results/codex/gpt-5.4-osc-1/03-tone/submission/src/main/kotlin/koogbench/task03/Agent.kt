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
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for reporting whether a piece of text is positive, negative, or neutral in tone.")
public class ToneAnalysisTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use this when the user's text sounds clearly positive, upbeat, satisfied, or enthusiastic.")
    public fun positiveToneAnalyzer(
        @LLMDescription("The original user text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use this when the user's text sounds clearly negative, upset, critical, or disappointed.")
    public fun negativeToneAnalyzer(
        @LLMDescription("The original user text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use this when the user's text sounds balanced, factual, mixed, or emotionally neutral.")
    public fun neutralToneAnalyzer(
        @LLMDescription("The original user text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toneTools = ToneAnalysisTools()
    val tools = ToolRegistry {
        tools(toneTools.asTools())
    }

    val toneStrategy = strategy<String, String>("tone-analyzer") {
        val selectToneTool by nodeLLMRequestOnlyCallingTools()
        val executeToneTool by nodeExecuteTool()
        val composeAnswer by nodeLLMSendToolResult()

        edge(nodeStart forwardTo selectToneTool)
        edge(selectToneTool forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo composeAnswer)
        edge(composeAnswer forwardTo executeToneTool onToolCall { true })
        edge(composeAnswer forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneStrategy,
        toolRegistry = tools,
        systemPrompt = """
            You analyze the tone of a short text.
            First, call exactly one tool:
            - use positive_tone_analyzer for positive tone
            - use negative_tone_analyzer for negative tone
            - use neutral_tone_analyzer for neutral, factual, or mixed tone
            Always pass the user's full original text as the `text` argument.
            Do not answer before using a tool.
            After receiving the tool result, reply with one short natural-language sentence that states the detected tone.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
