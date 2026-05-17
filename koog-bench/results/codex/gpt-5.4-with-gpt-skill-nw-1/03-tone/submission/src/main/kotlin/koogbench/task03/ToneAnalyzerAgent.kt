package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.strategy.chatAgentStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You analyze the tone of a single user-provided text.

Classify the text as exactly one of: positive, negative, or neutral.

Rules:
- Always call exactly one tone-analysis tool before answering.
- Choose the tool whose name matches the detected tone.
- After the tool returns, answer in one short natural-language sentence.
- The final answer must explicitly contain the detected tone word.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(ToneTools())
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        agentConfig = AIAgentConfig(
            prompt = prompt("task03-tone-analyzer") {
                system(SYSTEM_PROMPT.trimIndent())
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 3,
        ),
    ) {
        installExtraFeatures()
    }
}

@LLMDescription("Deterministic tools for reporting the tone of a text.")
class ToneTools : ToolSet {
    @Tool
    @LLMDescription("Use when the provided text has a positive tone.")
    fun positive_tone_analyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String {
        return "The text has a positive tone."
    }

    @Tool
    @LLMDescription("Use when the provided text has a negative tone.")
    fun negative_tone_analyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String {
        return "The text has a negative tone."
    }

    @Tool
    @LLMDescription("Use when the provided text has a neutral tone.")
    fun neutral_tone_analyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String {
        return "The text has a neutral tone."
    }
}
