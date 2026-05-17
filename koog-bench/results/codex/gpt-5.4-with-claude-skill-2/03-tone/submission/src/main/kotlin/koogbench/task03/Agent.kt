package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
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

private object PositiveToneAnalyzer : SimpleTool<PositiveToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "positive_tone_analyzer",
    description = "Use this when the text is clearly positive, optimistic, praising, or happy.",
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

private object NegativeToneAnalyzer : SimpleTool<NegativeToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "negative_tone_analyzer",
    description = "Use this when the text is clearly negative, critical, upset, or pessimistic.",
) {
    @Serializable
    data class Args(val text: String)

    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

private object NeutralToneAnalyzer : SimpleTool<NeutralToneAnalyzer.Args>(
    argsType = typeToken<Args>(),
    name = "neutral_tone_analyzer",
    description = "Use this when the text is factual, balanced, or does not lean positive or negative.",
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

    val agentStrategy = strategy<String, String>("tone_analyzer_strategy") {
        val nodeSendInput by nodeLLMRequest("send_input")
        val nodeExecuteTool by nodeExecuteTool("execute_tool")
        val nodeSendToolResult by nodeLLMSendToolResult("send_tool_result")

        edge(nodeStart forwardTo nodeSendInput)
        edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
        edge(nodeExecuteTool forwardTo nodeSendToolResult)
        edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt =
            """
            You analyze the tone of exactly one input text.
            You must call exactly one of these tools: positive_tone_analyzer, negative_tone_analyzer, neutral_tone_analyzer.
            Pass the full user text as the tool argument field named text.
            After the tool returns, respond with the tool result verbatim and nothing else.
            """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
