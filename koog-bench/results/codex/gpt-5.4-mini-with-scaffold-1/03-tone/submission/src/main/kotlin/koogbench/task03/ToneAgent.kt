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
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You analyze the tone of the user's text.
Select exactly one tool:
- positive_tone_analyzer for clearly positive text
- negative_tone_analyzer for clearly negative text
- neutral_tone_analyzer for anything else

After the tool result is available, answer with one short natural-language sentence that states the detected tone.
"""

@LLMDescription("Tone-analysis tools used by the task03 agent")
internal class ToneToolSet : ToolSet {
    @Tool
    @LLMDescription("Analyze the text and return a result containing positive.")
    fun positive_tone_analyzer(text: String): String =
        "The text has a positive tone."

    @Tool
    @LLMDescription("Analyze the text and return a result containing negative.")
    fun negative_tone_analyzer(text: String): String =
        "The text has a negative tone."

    @Tool
    @LLMDescription("Analyze the text and return a result containing neutral.")
    fun neutral_tone_analyzer(text: String): String =
        "The text has a neutral tone."
}

private fun toneToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneToolSet().asTools())
}

private fun toneStrategy() = strategy<String, String>("task03 tone strategy") {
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
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        strategy = toneStrategy(),
        toolRegistry = toneToolRegistry(),
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
