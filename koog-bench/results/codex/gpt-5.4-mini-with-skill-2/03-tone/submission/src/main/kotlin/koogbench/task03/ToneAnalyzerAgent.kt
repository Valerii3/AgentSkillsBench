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
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class ToneAnalysisTools : ToolSet {
    @Tool
    fun positive_tone_analyzer(text: String): String =
        "The text has a positive tone."

    @Tool
    fun negative_tone_analyzer(text: String): String =
        "The text has a negative tone."

    @Tool
    fun neutral_tone_analyzer(text: String): String =
        "The text has a neutral tone."
}

private val toneToolRegistry: ToolRegistry = ToolRegistry {
    tools(ToneAnalysisTools())
}

private val toneAnalysisStrategy = strategy<String, String>("tone-analysis") {
    val callLLM by nodeLLMRequest(name = "analyzeTone", allowToolCalls = true)
    val executeTool by nodeExecuteTool(name = "executeToneTool")
    val sendToolResult by nodeLLMSendToolResult(name = "sendToneResult")

    edge(nodeStart forwardTo callLLM)
    edge(callLLM forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You analyze the tone of short user text.
        Decide whether the tone is positive, negative, or neutral.
        Use exactly one matching tool:
        - positive_tone_analyzer for positive tone
        - negative_tone_analyzer for negative tone
        - neutral_tone_analyzer for neutral tone
        After the tool returns, answer briefly in natural language and include the detected tone.
    """.trimIndent()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = toneAnalysisStrategy,
        toolRegistry = toneToolRegistry,
        systemPrompt = systemPrompt,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
