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

@LLMDescription("Tools that label a text as positive, negative, or neutral.")
class ToneToolSet : ToolSet {
    @Tool("positive_tone_analyzer")
    @LLMDescription("Use when the text has an overall positive, optimistic, or favorable tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool("negative_tone_analyzer")
    @LLMDescription("Use when the text has an overall negative, critical, upset, or unfavorable tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool("neutral_tone_analyzer")
    @LLMDescription("Use when the text has an overall neutral, factual, or mixed tone without clear sentiment.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a neutral tone."
}

fun createToneToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneToolSet().asTools())
}

private val toneAgentStrategy = strategy<String, String>("tone-analyzer-strategy") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createToneToolRegistry()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You analyze the tone of the user's text.
            Decide whether the tone is positive, negative, or neutral.
            You must call exactly one tool:
            - positive_tone_analyzer
            - negative_tone_analyzer
            - neutral_tone_analyzer
            Pass the full user text as the tool argument named text.
            After the tool returns, answer with one short natural-language sentence that states the detected tone.
        """.trimIndent(),
        maxIterations = 4,
        toolRegistry = toolRegistry,
        strategy = toneAgentStrategy,
    ) {
        installExtraFeatures()
    }
}
