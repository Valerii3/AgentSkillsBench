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
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private abstract class ToneTool(name: String, description: String, private val tone: String) :
    SimpleTool<ToneTool.Args>(argsSerializer = Args.serializer(), name = name, description = description) {
    @Serializable
    data class Args(@property:LLMDescription("The text to analyze") val text: String)
    override suspend fun execute(args: Args): String = "The text has a $tone tone."
}

private object PositiveToneTool : ToneTool("positive_tone_analyzer", "Analyzes positive tone", "positive")
private object NegativeToneTool : ToneTool("negative_tone_analyzer", "Analyzes negative tone", "negative")
private object NeutralToneTool : ToneTool("neutral_tone_analyzer", "Analyzes neutral tone", "neutral")

private val toneStrategy = strategy<String, String>("tone_analysis") {
    val sendInput by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo sendInput)
    edge((sendInput forwardTo nodeFinish) onAssistantMessage { true })
    edge((sendInput forwardTo executeTool) onToolCall { true })
    edge(executeTool forwardTo sendResult)
    edge((sendResult forwardTo executeTool) onToolCall { true })
    edge((sendResult forwardTo nodeFinish) onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PositiveToneTool)
        tool(NegativeToneTool)
        tool(NeutralToneTool)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("tone") {
            system("You analyze the tone of text using exactly one of the available tone tools.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = toneStrategy,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
