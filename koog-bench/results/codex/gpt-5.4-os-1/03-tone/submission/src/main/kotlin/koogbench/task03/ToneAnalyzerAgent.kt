package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.ReceivedToolResults
import ai.koog.agents.core.dsl.extension.ToolCalls
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeExecuteToolsAndGetResults
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.MessagePart
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val POSITIVE_TOOL = "positive_tone_analyzer"
private const val NEGATIVE_TOOL = "negative_tone_analyzer"
private const val NEUTRAL_TOOL = "neutral_tone_analyzer"

private enum class Tone {
    POSITIVE,
    NEGATIVE,
    NEUTRAL,
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneAnalyzerTools())
    }

    val strategy = strategy<String, String>("tone-analyzer") {
        val classify by node<String, ToolCalls>("classifyTone") { input ->
            buildToolCall(
                toolName = when (detectTone(input)) {
                    Tone.POSITIVE -> POSITIVE_TOOL
                    Tone.NEGATIVE -> NEGATIVE_TOOL
                    Tone.NEUTRAL -> NEUTRAL_TOOL
                },
                text = input,
            )
        }
        val executeTool by nodeExecuteToolsAndGetResults("executeToneTool")
        val formatResult by node<ReceivedToolResults, String>("formatResult") { results ->
            results.toolResults.singleOrNull()?.output
                ?: "The text has a neutral tone."
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo executeTool)
        edge(executeTool forwardTo formatResult)
        edge(formatResult forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("task03-tone") {
                system(
                    "You analyze the tone of short texts. " +
                        "The graph decides which tone tool to call and returns that tool result.",
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 8,
        ),
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = {
            installExtraFeatures()
        },
    )
}

public class ToneAnalyzerTools : ToolSet {
    @Tool(customName = POSITIVE_TOOL)
    fun positiveToneAnalyzer(text: String): String {
        return "The text has a positive tone."
    }

    @Tool(customName = NEGATIVE_TOOL)
    fun negativeToneAnalyzer(text: String): String {
        return "The text has a negative tone."
    }

    @Tool(customName = NEUTRAL_TOOL)
    fun neutralToneAnalyzer(text: String): String {
        return "The text has a neutral tone."
    }
}

private fun buildToolCall(toolName: String, text: String): ToolCalls {
    val call = MessagePart.Tool.Call(
        tool = toolName,
        args = buildJsonObject {
            put("text", text)
        },
    )
    return ToolCalls(listOf(call))
}

private fun detectTone(text: String): Tone {
    val normalized = text.lowercase()
    if (normalized.isBlank()) {
        return Tone.NEUTRAL
    }

    val tokens = TOKEN_REGEX.findAll(normalized).map { it.value }.toList()
    if (tokens.isEmpty()) {
        return Tone.NEUTRAL
    }

    var positiveScore = 0
    var negativeScore = 0
    var negateNext = false

    for (token in tokens) {
        when {
            token in NEGATIONS -> {
                negateNext = true
            }

            token in POSITIVE_WORDS -> {
                if (negateNext) negativeScore += 1 else positiveScore += 1
                negateNext = false
            }

            token in NEGATIVE_WORDS -> {
                if (negateNext) positiveScore += 1 else negativeScore += 1
                negateNext = false
            }

            else -> {
                negateNext = false
            }
        }
    }

    if ("!" in normalized && positiveScore > negativeScore) {
        positiveScore += 1
    }
    if ("..." in normalized && negativeScore > positiveScore) {
        negativeScore += 1
    }

    return when {
        positiveScore > negativeScore -> Tone.POSITIVE
        negativeScore > positiveScore -> Tone.NEGATIVE
        else -> Tone.NEUTRAL
    }
}

private val TOKEN_REGEX = Regex("[a-z']+")

private val NEGATIONS = setOf(
    "no",
    "not",
    "never",
    "hardly",
    "barely",
    "without",
    "isn't",
    "wasn't",
    "don't",
    "didn't",
    "can't",
    "couldn't",
    "won't",
)

private val POSITIVE_WORDS = setOf(
    "amazing",
    "awesome",
    "beautiful",
    "brilliant",
    "calm",
    "celebrate",
    "cheerful",
    "comfortable",
    "confident",
    "delightful",
    "enjoy",
    "excellent",
    "fantastic",
    "glad",
    "good",
    "great",
    "grateful",
    "happy",
    "helpful",
    "hopeful",
    "impressed",
    "joy",
    "joyful",
    "kind",
    "love",
    "loved",
    "lovely",
    "nice",
    "perfect",
    "pleasant",
    "positive",
    "relaxed",
    "satisfied",
    "smile",
    "strong",
    "thank",
    "thanks",
    "thrilled",
    "wonderful",
)

private val NEGATIVE_WORDS = setOf(
    "angry",
    "annoyed",
    "anxious",
    "awful",
    "bad",
    "broken",
    "complain",
    "confused",
    "disappointed",
    "disappointing",
    "dislike",
    "dreadful",
    "frustrated",
    "frustrating",
    "furious",
    "hate",
    "hated",
    "horrible",
    "hurt",
    "miserable",
    "negative",
    "poor",
    "regret",
    "rough",
    "sad",
    "scared",
    "stress",
    "stressed",
    "terrible",
    "tired",
    "ugly",
    "unhappy",
    "upset",
    "worse",
    "worst",
    "wrong",
)
