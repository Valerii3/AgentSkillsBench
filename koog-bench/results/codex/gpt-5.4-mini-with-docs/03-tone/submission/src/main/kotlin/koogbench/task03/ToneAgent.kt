package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.utils.time.KoogClock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

private const val POSITIVE_TOOL = "positive_tone_analyzer"
private const val NEGATIVE_TOOL = "negative_tone_analyzer"
private const val NEUTRAL_TOOL = "neutral_tone_analyzer"

@LLMDescription("Tools for analyzing text tone.")
class ToneAnalyzerTools : ToolSet {
    @Tool(customName = POSITIVE_TOOL)
    @LLMDescription("Analyzes text and returns a positive tone result.")
    fun positive_tone_analyzer(
        @LLMDescription("Text to analyze") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = NEGATIVE_TOOL)
    @LLMDescription("Analyzes text and returns a negative tone result.")
    fun negative_tone_analyzer(
        @LLMDescription("Text to analyze") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = NEUTRAL_TOOL)
    @LLMDescription("Analyzes text and returns a neutral tone result.")
    fun neutral_tone_analyzer(
        @LLMDescription("Text to analyze") text: String,
    ): String = "The text has a neutral tone."
}

@Serializable
private data class ToneToolArgs(val text: String)

private fun detectTone(text: String): String {
    val normalized = text.lowercase()
    val positive = listOf(
        "amazing", "awesome", "beautiful", "delight", "excellent", "fantastic",
        "good", "great", "happy", "love", "loved", "lovely", "nice", "positive",
        "pleasant", "thank", "thanks", "wonderful"
    )
    val negative = listOf(
        "angry", "bad", "awful", "disappoint", "frustrat", "hate", "horrible",
        "negative", "poor", "sad", "terrible", "ugly", "unhappy", "upset", "worst"
    )

    val positiveScore = positive.count { normalized.contains(it) }
    val negativeScore = negative.count { normalized.contains(it) }

    return when {
        positiveScore > negativeScore -> POSITIVE_TOOL
        negativeScore > positiveScore -> NEGATIVE_TOOL
        else -> NEUTRAL_TOOL
    }
}

private fun buildToneStrategy() = strategy<String, String>("tone-analyzer") {
    val selectToneTool by node<String, Message.Tool.Call>("selectToneTool") { input ->
        val toolName = detectTone(input)
        val args = Json.encodeToString(ToneToolArgs(input))

        Message.Tool.Call(
            id = UUID.randomUUID().toString(),
            tool = toolName,
            metaInfo = ResponseMetaInfo.create(KoogClock.System),
            content = args,
        )
    }

    val executeTool by nodeExecuteTool("executeToneTool")
    val sendToolResult by nodeLLMSendToolResult("sendToneToolResult")

    edge(nodeStart forwardTo selectToneTool)
    edge(selectToneTool forwardTo executeTool)
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalyzerTools())
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = buildToneStrategy(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
