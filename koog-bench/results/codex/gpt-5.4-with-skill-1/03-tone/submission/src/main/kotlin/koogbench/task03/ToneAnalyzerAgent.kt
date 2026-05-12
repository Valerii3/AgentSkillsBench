package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendMessageForceOneTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onCondition
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private enum class Tone {
    POSITIVE,
    NEGATIVE,
    NEUTRAL,
}

@Serializable
private data class ToneArgs(val text: String)

private class PositiveToneAnalyzerTool : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "positive_tone_analyzer",
    description = "Analyze text that has a positive tone.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a positive tone."
}

private class NegativeToneAnalyzerTool : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "negative_tone_analyzer",
    description = "Analyze text that has a negative tone.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a negative tone."
}

private class NeutralToneAnalyzerTool : SimpleTool<ToneArgs>(
    argsSerializer = ToneArgs.serializer(),
    name = "neutral_tone_analyzer",
    description = "Analyze text that has a neutral tone.",
) {
    override suspend fun execute(args: ToneArgs): String = "The text has a neutral tone."
}

private val positiveWords = setOf(
    "amazing", "awesome", "excellent", "fantastic", "good", "great", "happy",
    "joy", "love", "lovely", "nice", "outstanding", "pleased", "positive",
    "thankful", "wonderful",
)

private val negativeWords = setOf(
    "angry", "awful", "bad", "disappointed", "frustrated", "hate", "horrible",
    "negative", "poor", "sad", "terrible", "upset", "worried", "worse", "worst",
)

private fun detectTone(text: String): Tone {
    val lowered = text.lowercase()
    var score = 0

    positiveWords.forEach { word ->
        if (Regex("\\b$word\\b").containsMatchIn(lowered)) score += 1
    }
    negativeWords.forEach { word ->
        if (Regex("\\b$word\\b").containsMatchIn(lowered)) score -= 1
    }

    return when {
        score > 0 -> Tone.POSITIVE
        score < 0 -> Tone.NEGATIVE
        else -> Tone.NEUTRAL
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val positiveTool = PositiveToneAnalyzerTool()
    val negativeTool = NegativeToneAnalyzerTool()
    val neutralTool = NeutralToneAnalyzerTool()

    val strategy = strategy<String, String>("tone-analyzer") {
        val chooseTone by node<String, Tone>("chooseTone") { input ->
            detectTone(input)
        }
        val callPositiveTool by nodeLLMSendMessageForceOneTool(
            name = "callPositiveTool",
            tool = positiveTool,
        )
        val callNegativeTool by nodeLLMSendMessageForceOneTool(
            name = "callNegativeTool",
            tool = negativeTool,
        )
        val callNeutralTool by nodeLLMSendMessageForceOneTool(
            name = "callNeutralTool",
            tool = neutralTool,
        )
        val executeTool by nodeExecuteTool(name = "executeTool")
        val sendToolResult by nodeLLMSendToolResult(name = "sendToolResult")

        edge(nodeStart forwardTo chooseTone)

        edge(
            chooseTone forwardTo callPositiveTool
                onCondition { it == Tone.POSITIVE }
                transformed { agentInput }
        )
        edge(
            chooseTone forwardTo callNegativeTool
                onCondition { it == Tone.NEGATIVE }
                transformed { agentInput }
        )
        edge(
            chooseTone forwardTo callNeutralTool
                onCondition { it == Tone.NEUTRAL }
                transformed { agentInput }
        )

        edge(callPositiveTool forwardTo executeTool onToolCall { true })
        edge(callNegativeTool forwardTo executeTool onToolCall { true })
        edge(callNeutralTool forwardTo executeTool onToolCall { true })

        edge(
            callPositiveTool forwardTo nodeFinish
                onAssistantMessage { true }
                transformed { "The detected tone is positive." }
        )
        edge(
            callNegativeTool forwardTo nodeFinish
                onAssistantMessage { true }
                transformed { "The detected tone is negative." }
        )
        edge(
            callNeutralTool forwardTo nodeFinish
                onAssistantMessage { true }
                transformed { "The detected tone is neutral." }
        )

        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo executeTool onToolCall { true })
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        toolRegistry = ToolRegistry {
            tool(positiveTool)
            tool(negativeTool)
            tool(neutralTool)
        },
        systemPrompt = """
            You analyze the tone of user text.
            Use exactly one matching tone analyzer tool.
            Pass the full user input as the tool argument named text.
            After receiving the tool result, answer in one short sentence and include the detected tone.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
