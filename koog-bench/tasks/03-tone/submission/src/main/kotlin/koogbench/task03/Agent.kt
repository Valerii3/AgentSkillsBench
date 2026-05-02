package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.AIAgentEdgeBuilderIntermediate
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.utils.None
import ai.koog.agents.core.utils.Some
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable

@Serializable
data class Args(val text: String)

private object PositiveToneAnalyzerTool :
    SimpleTool<Args>(
        Args.serializer(),
        name = "positive_tone_analyzer",
        description = "Analyzes text and returns a positive tone verdict.",
    ) {
    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

private object NegativeToneAnalyzerTool :
    SimpleTool<Args>(
        Args.serializer(),
        name = "negative_tone_analyzer",
        description = "Analyzes text and returns a negative tone verdict.",
    ) {
    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

private object NeutralToneAnalyzerTool :
    SimpleTool<Args>(
        Args.serializer(),
        name = "neutral_tone_analyzer",
        description = "Analyzes text and returns a neutral tone verdict.",
    ) {
    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}

private val toneAnalyzerStrategy = strategy<String, String>("tone-analyzer") {
    val request by nodeLLMRequest("request")
    val execute by nodeExecuteTool("execute_tool")
    val send by nodeLLMSendToolResult("send_tool_result")

    then(nodeStart, request)

    edge(
        AIAgentEdgeBuilderIntermediate(request, execute) { _, output, _ ->
            when (output) {
                is Message.Tool.Call -> Some(output)
                else -> None
            }
        },
    )

    then(execute, send)

    edge(
        AIAgentEdgeBuilderIntermediate(send, nodeFinish) { _, output, _ ->
            Some(output.content)
        },
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        add(PositiveToneAnalyzerTool)
        add(NegativeToneAnalyzerTool)
        add(NeutralToneAnalyzerTool)
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(
            "You are a tone analyzer. For each user input, call exactly one tool with the user's full text in the text field. " +
                "Choose positive_tone_analyzer for positive tone, negative_tone_analyzer for negative tone, " +
                "or neutral_tone_analyzer for neutral tone. Return the tool result as the final answer.",
        )
        .toolRegistry(toolRegistry)
        .graphStrategy(toneAnalyzerStrategy)
        .install(installExtraFeatures)
        .build()
}
