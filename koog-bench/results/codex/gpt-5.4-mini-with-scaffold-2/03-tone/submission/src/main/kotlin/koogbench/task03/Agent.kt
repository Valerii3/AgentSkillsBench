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

@LLMDescription("Tools for analyzing whether text is positive, negative, or neutral in tone.")
private class ToneToolSet : ToolSet {
    @Tool
    @LLMDescription("Analyze the supplied text and return a result that says it has a positive tone.")
    fun positive_tone_analyzer(text: String): String = "The text has a positive tone."

    @Tool
    @LLMDescription("Analyze the supplied text and return a result that says it has a negative tone.")
    fun negative_tone_analyzer(text: String): String = "The text has a negative tone."

    @Tool
    @LLMDescription("Analyze the supplied text and return a result that says it has a neutral tone.")
    fun neutral_tone_analyzer(text: String): String = "The text has a neutral tone."
}

private fun toneToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneToolSet().asTools())
}

private val toneStrategy = strategy<String, String>("tone analyzer strategy") {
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
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You analyze the tone of short user text.
            Decide whether the tone is positive, negative, or neutral.
            Always call exactly one matching tool with the user's original text before answering.
            Use positive_tone_analyzer for positive tone, negative_tone_analyzer for negative tone,
            and neutral_tone_analyzer for anything else.
            Use the tool result to produce one short natural-language answer that states the tone.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
        strategy = toneStrategy,
        toolRegistry = toneToolRegistry(),
    ) {
        installExtraFeatures()
    }
