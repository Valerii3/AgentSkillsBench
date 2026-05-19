package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tool.KoogTool
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
data class TextInput(val text: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val builder = GraphAIAgent.Builder<String, String>(executor)

    // Add positive tone analyzer tool
    builder.addTool(
        KoogTool.defineSimpleTool<TextInput>(
            name = "positive_tone_analyzer",
            description = "Analyzes if the given text expresses a positive tone"
        ) { input ->
            "The text has a positive tone."
        }
    )

    // Add negative tone analyzer tool
    builder.addTool(
        KoogTool.defineSimpleTool<TextInput>(
            name = "negative_tone_analyzer",
            description = "Analyzes if the given text expresses a negative tone"
        ) { input ->
            "The text has a negative tone."
        }
    )

    // Add neutral tone analyzer tool
    builder.addTool(
        KoogTool.defineSimpleTool<TextInput>(
            name = "neutral_tone_analyzer",
            description = "Analyzes if the given text expresses a neutral tone"
        ) { input ->
            "The text has a neutral tone."
        }
    )

    // Set system prompt
    builder.systemPrompt("""
        You are a tone analyzer agent. When given text, analyze its tone and call the appropriate tool:
        - If the tone is positive, call positive_tone_analyzer with the text
        - If the tone is negative, call negative_tone_analyzer with the text
        - If the tone is neutral, call neutral_tone_analyzer with the text

        Always use exactly one of the available tools and return its result to the user.
    """.trimIndent())

    // Install extra features
    builder.installExtraFeatures()

    // Build and return the agent
    return builder.build()
}
