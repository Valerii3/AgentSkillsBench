package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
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
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams

private const val POSITIVE_TOOL_NAME = "positive_tone_analyzer"
private const val NEGATIVE_TOOL_NAME = "negative_tone_analyzer"
private const val NEUTRAL_TOOL_NAME = "neutral_tone_analyzer"

@LLMDescription("Tools for classifying a text as positive, negative, or neutral in tone.")
private class ToneTools : ToolSet {
    @Tool(customName = POSITIVE_TOOL_NAME)
    @LLMDescription("Use this only when the provided text clearly has a positive tone.")
    fun analyzePositive(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = NEGATIVE_TOOL_NAME)
    @LLMDescription("Use this only when the provided text clearly has a negative tone.")
    fun analyzeNegative(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = NEUTRAL_TOOL_NAME)
    @LLMDescription("Use this when the provided text is neutral, mixed, factual, or unclear in tone.")
    fun analyzeNeutral(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a neutral tone."
}

private val toneToolRegistry = ToolRegistry {
    tools(ToneTools())
}

private val toneStrategy = strategy<String, String>("tone-analyzer") {
    val requestTone by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestTone)
    edge(requestTone forwardTo executeTool onToolCall { true })
    edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt(
            id = "tone-analyzer",
            params = LLMParams(temperature = 0.0),
        ) {
            system(
                """
                You analyze the tone of one user-provided text.
                Decide whether the tone is positive, negative, or neutral.
                Always call exactly one of these tools: $POSITIVE_TOOL_NAME, $NEGATIVE_TOOL_NAME, or $NEUTRAL_TOOL_NAME.
                Pass the full user text as the tool argument named text.
                After receiving the tool result, answer with one short natural-language sentence that states the detected tone.
                Do not ask follow-up questions and do not use any other tool.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = toneStrategy,
        toolRegistry = toneToolRegistry,
        agentConfig = agentConfig,
    ) {
        installExtraFeatures()
    }
}
