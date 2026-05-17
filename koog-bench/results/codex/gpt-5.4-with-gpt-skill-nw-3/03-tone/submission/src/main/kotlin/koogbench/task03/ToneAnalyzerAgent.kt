package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.entity.AIAgentGraphStrategy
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
import kotlin.reflect.typeOf

private const val POSITIVE_TONE_ANALYZER = "positive_tone_analyzer"
private const val NEGATIVE_TONE_ANALYZER = "negative_tone_analyzer"
private const val NEUTRAL_TONE_ANALYZER = "neutral_tone_analyzer"

@LLMDescription("Tools for analyzing whether a text has a positive, negative, or neutral tone.")
private class ToneAnalyzerTools : ToolSet {
    @Tool(customName = POSITIVE_TONE_ANALYZER)
    @LLMDescription("Use this only when the text clearly has a positive tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = NEGATIVE_TONE_ANALYZER)
    @LLMDescription("Use this only when the text clearly has a negative tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = NEUTRAL_TONE_ANALYZER)
    @LLMDescription("Use this only when the text is factual, mixed, or emotionally neutral.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze for tone.")
        text: String,
    ): String = "The text has a neutral tone."
}

private fun toneToolRegistry(): ToolRegistry =
    ToolRegistry {
        tools(ToneAnalyzerTools())
    }

private fun toneStrategy(): AIAgentGraphStrategy<String, String> =
    strategy("Tone analyzer") {
        val requestToneDecision by nodeLLMRequest()
        val executeToneTool by nodeExecuteTool()
        val sendToneToolResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestToneDecision)
        edge(requestToneDecision forwardTo nodeFinish onAssistantMessage { true })
        edge(requestToneDecision forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo sendToneToolResult)
        edge(sendToneToolResult forwardTo executeToneTool onToolCall { true })
        edge(sendToneToolResult forwardTo nodeFinish onAssistantMessage { true })
    }

private fun toneConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("tone-analyzer-agent") {
            system(
                """
                You analyze the tone of a single user text.
                Decide whether the tone is positive, negative, or neutral.
                You must call exactly one tool before giving the final answer:
                - $POSITIVE_TONE_ANALYZER for positive tone
                - $NEGATIVE_TONE_ANALYZER for negative tone
                - $NEUTRAL_TONE_ANALYZER for neutral tone

                Pass the full user text as the `text` argument.
                After the tool result is available, reply with one short natural-language sentence that states the detected tone.
                Do not mention uncertainty, and do not skip the tool call.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent<String, String>(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = toneConfig(),
        strategy = toneStrategy(),
        toolRegistry = toneToolRegistry(),
        installFeatures = installExtraFeatures,
    )
