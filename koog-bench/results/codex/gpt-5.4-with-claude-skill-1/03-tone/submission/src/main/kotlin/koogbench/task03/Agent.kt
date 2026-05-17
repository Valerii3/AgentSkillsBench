package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private const val POSITIVE_TOOL_NAME = "positive_tone_analyzer"
private const val NEGATIVE_TOOL_NAME = "negative_tone_analyzer"
private const val NEUTRAL_TOOL_NAME = "neutral_tone_analyzer"

@Serializable
private data class ToneArgs(val text: String)

private class ToneTool(
    name: String,
    description: String,
    private val tone: String,
) : SimpleTool<ToneArgs>(
    argsType = typeToken<ToneArgs>(),
    name = name,
    description = description,
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a $tone tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(
            ToneTool(
                name = POSITIVE_TOOL_NAME,
                description = "Use for text with clearly positive sentiment such as praise, joy, gratitude, optimism, or approval.",
                tone = "positive",
            )
        )
        tool(
            ToneTool(
                name = NEGATIVE_TOOL_NAME,
                description = "Use for text with clearly negative sentiment such as anger, criticism, disappointment, sadness, or frustration.",
                tone = "negative",
            )
        )
        tool(
            ToneTool(
                name = NEUTRAL_TOOL_NAME,
                description = "Use for text that is factual, balanced, descriptive, mixed, or lacks strong positive or negative sentiment.",
                tone = "neutral",
            )
        )
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt =
            """
            You are a tone analyzer.
            Choose exactly one tool that best matches the user's text.
            Always call one of the available tone analyzer tools before answering.
            Pass the full user text into the tool argument named text.
            After the tool returns, answer with the tool result verbatim and nothing else.
            """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    val agentStrategy = strategy<String, String>("tone-analysis-agent") {
        val requestTone by nodeLLMRequest("requestTone")
        val executeToneTool by nodeExecuteTool("executeToneTool")
        val sendToneResult by nodeLLMSendToolResult("sendToneResult")

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo executeToneTool onToolCall { true })
        edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
        edge(executeToneTool forwardTo sendToneResult)
        edge(sendToneResult forwardTo executeToneTool onToolCall { true })
        edge(sendToneResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return GraphAIAgent(
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
