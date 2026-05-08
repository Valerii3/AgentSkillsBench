package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.nodeExecuteTool
import ai.koog.agents.core.dsl.builder.nodeLLMSendMessageForceOneTool
import ai.koog.agents.core.dsl.builder.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.forwardTo
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onCondition
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import kotlinx.serialization.Serializable

@Serializable
private enum class Tone {
    POSITIVE,
    NEGATIVE,
    NEUTRAL,
}

@Serializable
private data class ToneSelection(
    val text: String,
    val tone: Tone,
)

@LLMDescription("Tools for analyzing the tone of short text.")
private class ToneAnalyzerTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use when the text has a positive tone. Accepts the text to analyze and returns a short result containing positive.")
    fun positiveToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use when the text has a negative tone. Accepts the text to analyze and returns a short result containing negative.")
    fun negativeToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use when the text has a neutral tone. Accepts the text to analyze and returns a short result containing neutral.")
    fun neutralToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

private val toneTools = ToneAnalyzerTools()

private val toneModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.Temperature,
    ),
    contextLength = 128_000L,
    maxOutputTokens = 256L,
)

private fun classifyTone(text: String): Tone {
    val lower = text.lowercase()

    val positiveHits = positiveKeywords.count { it in lower }
    val negativeHits = negativeKeywords.count { it in lower }

    return when {
        positiveHits > negativeHits && positiveHits > 0 -> Tone.POSITIVE
        negativeHits > positiveHits && negativeHits > 0 -> Tone.NEGATIVE
        else -> Tone.NEUTRAL
    }
}

private val positiveKeywords = setOf(
    "amazing",
    "awesome",
    "excellent",
    "fantastic",
    "good",
    "glad",
    "great",
    "happy",
    "love",
    "nice",
    "pleased",
    "wonderful",
)

private val negativeKeywords = setOf(
    "angry",
    "annoying",
    "awful",
    "bad",
    "disappoint",
    "frustrated",
    "hate",
    "horrible",
    "sad",
    "terrible",
    "upset",
    "worse",
    "worst",
)

private fun toneStrategy() = strategy<String, String>("tone-analyzer-graph") {
    val classify by node<String, ToneSelection>("classifyTone") { input ->
        ToneSelection(
            text = input,
            tone = classifyTone(input),
        )
    }

    val positiveCall by nodeLLMSendMessageForceOneTool(
        name = "callPositiveToneAnalyzer",
        tool = toneTools.getTool("positive_tone_analyzer"),
    )
    val negativeCall by nodeLLMSendMessageForceOneTool(
        name = "callNegativeToneAnalyzer",
        tool = toneTools.getTool("negative_tone_analyzer"),
    )
    val neutralCall by nodeLLMSendMessageForceOneTool(
        name = "callNeutralToneAnalyzer",
        tool = toneTools.getTool("neutral_tone_analyzer"),
    )

    val executeTool by nodeExecuteTool("executeToneAnalyzerTool")
    val sendResult by nodeLLMSendToolResult("composeToneAnswer")

    edge(nodeStart forwardTo classify)

    edge(
        classify forwardTo positiveCall
            onCondition { it.tone == Tone.POSITIVE }
            transformed { it.text },
    )
    edge(
        classify forwardTo negativeCall
            onCondition { it.tone == Tone.NEGATIVE }
            transformed { it.text },
    )
    edge(
        classify forwardTo neutralCall
            onCondition { it.tone == Tone.NEUTRAL }
            transformed { it.text },
    )

    edge(positiveCall forwardTo executeTool onToolCall { true })
    edge(negativeCall forwardTo executeTool onToolCall { true })
    edge(neutralCall forwardTo executeTool onToolCall { true })

    edge(executeTool forwardTo sendResult)
    edge(sendResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendResult forwardTo executeTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = toneModel,
    strategy = toneStrategy(),
    toolRegistry = ToolRegistry {
        tools(toneTools)
    },
    systemPrompt = """
        You are a tone analyzer.
        After a tone tool returns a result, reply with one short natural-language sentence that states the tone.
        Keep the response concise and do not add extra commentary.
    """.trimIndent(),
    temperature = 0.0,
    maxIterations = 6,
    installFeatures = installExtraFeatures,
)
