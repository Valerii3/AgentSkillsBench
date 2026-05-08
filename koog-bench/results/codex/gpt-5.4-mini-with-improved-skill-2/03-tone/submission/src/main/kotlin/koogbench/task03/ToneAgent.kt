package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor

private enum class Tone {
    Positive,
    Negative,
    Neutral,
}

private data class ToneDecision(
    val text: String,
    val tone: Tone,
)

private fun detectTone(text: String): Tone {
    val normalized = text.lowercase()

    if (normalized.isBlank()) return Tone.Neutral

    val positiveMarkers = listOf(
        "great", "good", "love", "wonderful", "excellent", "amazing",
        "fantastic", "happy", "delight", "pleased", "nice", "awesome",
        "glad", "positive", "brilliant", "cheerful",
    )
    val negativeMarkers = listOf(
        "bad", "terrible", "awful", "hate", "sad", "angry", "horrible",
        "worst", "poor", "upset", "disappoint", "negative", "annoyed",
        "frustrated", "disappointed", "miserable",
    )

    val positiveScore = positiveMarkers.count { marker -> normalized.contains(marker) }
    val negativeScore = negativeMarkers.count { marker -> normalized.contains(marker) }

    return when {
        positiveScore > negativeScore -> Tone.Positive
        negativeScore > positiveScore -> Tone.Negative
        else -> Tone.Neutral
    }
}

@LLMDescription("Tools for analyzing the tone of user-provided text.")
class ToneAnalyzerTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use when the text has a positive tone. Returns a short result that includes positive.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use when the text has a negative tone. Returns a short result that includes negative.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use when the text has a neutral tone. Returns a short result that includes neutral.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toneTools = ToneAnalyzerTools()
    val toolRegistry = ToolRegistry {
        tools(toneTools)
    }

    val strategy = strategy<String, String>("tone-analysis") {
        val classify by node<String, ToneDecision> { input ->
            ToneDecision(
                text = input,
                tone = detectTone(input),
            )
        }

        val positive by node<ToneDecision, String> { decision ->
            toneTools.positiveToneAnalyzer(decision.text)
        }
        val negative by node<ToneDecision, String> { decision ->
            toneTools.negativeToneAnalyzer(decision.text)
        }
        val neutral by node<ToneDecision, String> { decision ->
            toneTools.neutralToneAnalyzer(decision.text)
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo positive onCondition { it.tone == Tone.Positive })
        edge(classify forwardTo negative onCondition { it.tone == Tone.Negative })
        edge(classify forwardTo neutral onCondition { it.tone == Tone.Neutral })
        edge(positive forwardTo nodeFinish)
        edge(negative forwardTo nodeFinish)
        edge(neutral forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = strategy,
        toolRegistry = toolRegistry,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
