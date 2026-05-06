package koogbench.task03

import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.dsl.builder.AIAgentGraphStrategyBuilder
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendMessageForceOneTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.reflect.typeOf

private enum class Tone {
    POSITIVE,
    NEGATIVE,
    NEUTRAL,
}

private data class ToneSelection(
    val tone: Tone,
    val text: String,
)

@LLMDescription("Tools that analyze a text's tone.")
private object ToneTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Returns a short result stating that the text has a positive tone.")
    fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Returns a short result stating that the text has a negative tone.")
    fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Returns a short result stating that the text has a neutral tone.")
    fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

private val positiveKeywords = setOf(
    "amazing",
    "awesome",
    "excellent",
    "good",
    "great",
    "happy",
    "love",
    "nice",
    "wonderful",
    "yay",
)

private val negativeKeywords = setOf(
    "awful",
    "bad",
    "angry",
    "disappointed",
    "hate",
    "horrible",
    "sad",
    "terrible",
    "upset",
    "worse",
)

private fun classifyTone(text: String): Tone {
    val normalized = text.lowercase()
    val positiveHits = positiveKeywords.count { normalized.contains(it) }
    val negativeHits = negativeKeywords.count { normalized.contains(it) }

    return when {
        positiveHits > negativeHits -> Tone.POSITIVE
        negativeHits > positiveHits -> Tone.NEGATIVE
        else -> Tone.NEUTRAL
    }
}

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): GraphAIAgent<String, String> {
    val toneTools = ToneTools.asTools()
    val toolRegistry = ToolRegistry {
        tools(toneTools)
    }

    val positiveTool = toneTools.first { it.name == "positive_tone_analyzer" }
    val negativeTool = toneTools.first { it.name == "negative_tone_analyzer" }
    val neutralTool = toneTools.first { it.name == "neutral_tone_analyzer" }

    val strategy = AIAgentGraphStrategyBuilder<String, String>(
        name = "tone-analyzer-strategy",
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        toolSelectionStrategy = ToolSelectionStrategy.ALL,
    ).apply {
        val selectTone by node("selectTone") { input: String ->
            ToneSelection(
                tone = classifyTone(input),
                text = input,
            )
        }

        val callPositive by nodeLLMSendMessageForceOneTool("callPositiveToneTool", positiveTool)
        val callNegative by nodeLLMSendMessageForceOneTool("callNegativeToneTool", negativeTool)
        val callNeutral by nodeLLMSendMessageForceOneTool("callNeutralToneTool", neutralTool)
        val executeToolCall by nodeExecuteTool("executeToneTool")

        edge(nodeStart forwardTo selectTone)

        edge(
            (selectTone forwardTo callPositive)
                onCondition { it.tone == Tone.POSITIVE }
                transformed { it.text },
        )
        edge(
            (selectTone forwardTo callNegative)
                onCondition { it.tone == Tone.NEGATIVE }
                transformed { it.text },
        )
        edge(
            (selectTone forwardTo callNeutral)
                onCondition { it.tone == Tone.NEUTRAL }
                transformed { it.text },
        )

        edge(callPositive forwardTo executeToolCall onToolCall { true })
        edge(callNegative forwardTo executeToolCall onToolCall { true })
        edge(callNeutral forwardTo executeToolCall onToolCall { true })
        edge(executeToolCall forwardTo nodeFinish transformed { it.content })
    }.build()

    val agentConfig = AIAgentConfig(
        prompt = prompt("tone-analyzer") {
            system(
                "You analyze the tone of short user text. Use the selected tone-analysis tool and then answer with a short, natural sentence that states the detected tone."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 3,
    )

    return GraphAIAgent(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
