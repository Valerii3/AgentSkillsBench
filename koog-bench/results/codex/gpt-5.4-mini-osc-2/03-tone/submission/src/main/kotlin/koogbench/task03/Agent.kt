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

@LLMDescription("Tone analysis tools.")
public class ToneToolSet : ToolSet {
    @Tool("positive_tone_analyzer")
    @LLMDescription("Returns a positive tone verdict.")
    fun positiveTone(args: Args): String = "The text has a positive tone."

    @Tool("negative_tone_analyzer")
    @LLMDescription("Returns a negative tone verdict.")
    fun negativeTone(args: Args): String = "The text has a negative tone."

    @Tool("neutral_tone_analyzer")
    @LLMDescription("Returns a neutral tone verdict.")
    fun neutralTone(args: Args): String = "The text has a neutral tone."
}

@LLMDescription("Arguments passed to the tone analyzer tools.")
public data class Args(
    @LLMDescription("The text to analyze.")
    val text: String,
)

private fun toneAnalysisStrategy() = strategy<String, String>("tone-analysis") {
    val request by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo request)
    edge(request forwardTo executeTool onToolCall { true })
    edge(request forwardTo nodeFinish onAssistantMessage { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

private fun toneToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    systemPrompt = """
        You are a tone analyzer.
        Choose exactly one tool based on the sentiment of the user's text:
        - positive_tone_analyzer for positive text
        - negative_tone_analyzer for negative text
        - neutral_tone_analyzer for neutral text
        Return the tool result as the final answer.
    """.trimIndent(),
    temperature = 0.0,
    maxIterations = 4,
    strategy = toneAnalysisStrategy(),
    toolRegistry = toneToolRegistry(),
) {
    installExtraFeatures()
}
