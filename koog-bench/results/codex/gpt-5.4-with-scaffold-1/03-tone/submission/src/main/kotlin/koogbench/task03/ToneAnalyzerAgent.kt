package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.environment.ReceivedToolResult
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private const val POSITIVE_TOOL_NAME = "positive_tone_analyzer"
private const val NEGATIVE_TOOL_NAME = "negative_tone_analyzer"
private const val NEUTRAL_TOOL_NAME = "neutral_tone_analyzer"

@Serializable
data class ToneToolArgs(val text: String)

private class ToneAnalyzerTool(
    name: String,
    private val tone: String,
) : SimpleTool<ToneToolArgs>(
    argsType = typeToken<ToneToolArgs>(),
    name = name,
    description = "Use this when the provided text has a $tone tone. Pass the original text in the `text` argument.",
) {
    override suspend fun execute(args: ToneToolArgs): String = "The text has a $tone tone."
}

private val positiveToneTool = ToneAnalyzerTool(
    name = POSITIVE_TOOL_NAME,
    tone = "positive",
)

private val negativeToneTool = ToneAnalyzerTool(
    name = NEGATIVE_TOOL_NAME,
    tone = "negative",
)

private val neutralToneTool = ToneAnalyzerTool(
    name = NEUTRAL_TOOL_NAME,
    tone = "neutral",
)

private val toneToolRegistry = ToolRegistry {
    tool(positiveToneTool)
    tool(negativeToneTool)
    tool(neutralToneTool)
}

private val toneStrategy = strategy<String, String>("tone_analyzer") {
    val selectToneTool by node<String, Message.Response>("selectToneTool") { text ->
        llm.writeSession {
            appendPrompt {
                user(
                    """
                    Analyze the tone of the text below.
                    Decide whether it is positive, negative, or neutral.
                    Call exactly one matching tone analyzer tool.
                    Set the tool argument named `text` to the original text.

                    Text:
                    $text
                    """.trimIndent()
                )
            }

            requestLLMOnlyCallingTools()
        }
    }

    val insistOnToolCall by node<String, Message.Response>("insistOnToolCall") {
        llm.writeSession {
            appendPrompt {
                user(
                    """
                    Do not answer directly.
                    Call exactly one of these tools now: $POSITIVE_TOOL_NAME, $NEGATIVE_TOOL_NAME, $NEUTRAL_TOOL_NAME.
                    Use the original text in the `text` argument.
                    """.trimIndent()
                )
            }

            requestLLMOnlyCallingTools()
        }
    }

    val executeToneTool by nodeExecuteTool("executeToneTool")

    val formatToneAnswer by node<ReceivedToolResult, String>("formatToneAnswer") { result ->
        val detectedTone = when (result.tool) {
            POSITIVE_TOOL_NAME -> "positive"
            NEGATIVE_TOOL_NAME -> "negative"
            NEUTRAL_TOOL_NAME -> "neutral"
            else -> null
        }

        if (detectedTone == null) {
            result.content
        } else {
            "Detected tone: $detectedTone. ${result.content}"
        }
    }

    nodeStart then selectToneTool

    edge(selectToneTool forwardTo executeToneTool onToolCall { true })
    edge(selectToneTool forwardTo insistOnToolCall onAssistantMessage { true })

    edge(insistOnToolCall forwardTo insistOnToolCall onAssistantMessage { true })
    edge(insistOnToolCall forwardTo executeToneTool onToolCall { true })

    executeToneTool then formatToneAnswer then nodeFinish
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
        You are a tone analyzer.
        Determine whether the user's text is positive, negative, or neutral.
        You must choose one of the available tone analyzer tools and never invent any other tone labels.
        """.trimIndent(),
        maxAgentIterations = 6,
    )

    return AIAgent.builder()
        .promptExecutor(executor)
        .agentConfig(config)
        .toolRegistry(toneToolRegistry)
        .graphStrategy(toneStrategy)
        .install(installExtraFeatures)
        .build()
}
