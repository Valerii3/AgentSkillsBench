package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

private const val POSITIVE_TOOL_NAME = "positive_tone_analyzer"
private const val NEGATIVE_TOOL_NAME = "negative_tone_analyzer"
private const val NEUTRAL_TOOL_NAME = "neutral_tone_analyzer"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent(executor) {
        installExtraFeatures()

        tool(POSITIVE_TOOL_NAME) { text: String ->
            "The text has a positive tone: $text"
        }
        tool(NEGATIVE_TOOL_NAME) { text: String ->
            "The text has a negative tone: $text"
        }
        tool(NEUTRAL_TOOL_NAME) { text: String ->
            "The text has a neutral tone: $text"
        }

        systemPrompt(
            """
            You analyze the tone of the user's text.
            Pick exactly one tool based on whether the text is positive, negative, or neutral.
            Use the tool result to produce a short natural-language response that states the tone.
            """.trimIndent(),
        )

        graph {
            input<String>("text")

            node("classify") {
                llm {
                    prompt(
                        """
                        Decide the tone of this text and call the matching tool.
                        Text: {{input.text}}
                        """.trimIndent(),
                    )
                }
            }

            node("finalize") {
                llm {
                    prompt(
                        """
                        Write a short response using the tool result.
                        Tool result: {{classify.result}}
                        """.trimIndent(),
                    )
                }
            }

            edge("classify", "finalize")
            output("finalize")
        }
    }
}
