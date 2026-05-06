package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private const val SYSTEM_PROMPT = """
You analyze the tone of the user's text.
Choose exactly one tool:
- positive_tone_analyzer for positive or upbeat text
- negative_tone_analyzer for negative or critical text
- neutral_tone_analyzer for everything else

After the tool result is provided, return the tool result verbatim.
""".trimIndent()

private object PositiveToneAnalyzer : SimpleTool<PositiveToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "positive_tone_analyzer",
    description = "Analyzes text and reports a positive tone."
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<NegativeToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "negative_tone_analyzer",
    description = "Analyzes text and reports a negative tone."
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<NeutralToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "neutral_tone_analyzer",
    description = "Analyzes text and reports a neutral tone."
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PositiveToneAnalyzer)
        tool(NegativeToneAnalyzer)
        tool(NeutralToneAnalyzer)
    }

    val strategy = strategy<String, String>("tone_analyzer") {
        val nodeCallLLM by nodeLLMRequest("call_llm")
        val nodeExecuteTool by nodeExecuteTool("execute_tool")
        val nodeSendToolResult by nodeLLMSendToolResult("send_tool_result")

        edge(nodeStart forwardTo nodeCallLLM)

        edge(nodeCallLLM forwardTo nodeExecuteTool onToolCall(PositiveToneAnalyzer))
        edge(nodeCallLLM forwardTo nodeExecuteTool onToolCall(NegativeToneAnalyzer))
        edge(nodeCallLLM forwardTo nodeExecuteTool onToolCall(NeutralToneAnalyzer))
        edge(
            nodeCallLLM forwardTo nodeFinish
                onAssistantMessage { true }
                transformed { it.content }
        )

        edge(nodeExecuteTool forwardTo nodeSendToolResult)

        edge(
            nodeSendToolResult forwardTo nodeExecuteTool onToolCall(PositiveToneAnalyzer)
        )
        edge(
            nodeSendToolResult forwardTo nodeExecuteTool onToolCall(NegativeToneAnalyzer)
        )
        edge(
            nodeSendToolResult forwardTo nodeExecuteTool onToolCall(NeutralToneAnalyzer)
        )
        edge(
            nodeSendToolResult forwardTo nodeFinish
                onAssistantMessage { true }
                transformed { it.content }
        )
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = SYSTEM_PROMPT,
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
