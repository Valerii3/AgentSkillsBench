package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Suppress("unused")
@SerialName("UserRequestType")
@Serializable
@LLMDescription("Type of user request: Transfer or Analytics")
enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("Bank request classified by the agent.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Type of request: Transfer or Analytics") val requestType: RequestType,
    @property:LLMDescription("Actual request") val userRequest: String,
)

private object NoopTransferTool :
    SimpleTool<NoopTransferTool.Args>(Args.serializer(), name = "doTransfer", description = "noop") {
    @Serializable data class Args(@property:LLMDescription("a") val ack: String = "ok")
    override suspend fun execute(args: Args): String = "Transfer done"
}

private object NoopAnalyticsTool :
    SimpleTool<NoopAnalyticsTool.Args>(Args.serializer(), name = "doAnalytics", description = "noop") {
    @Serializable data class Args(@property:LLMDescription("a") val ack: String = "ok")
    override suspend fun execute(args: Args): String = "Analytics done"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(NoopTransferTool)
        tool(NoopAnalyticsTool)
    }

    val routerStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest> {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>()
            edge(nodeStart forwardTo classify)
            edge(classify forwardTo nodeFinish transformed { it.getOrThrow().data })
        }

        val transferBranch by node<ClassifiedBankRequest, String> { _ -> "Transfer done" }
        val analyticsBranch by node<ClassifiedBankRequest, String> { _ -> "Analytics done" }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    val cfg = AIAgentConfig(
        prompt = prompt("router") { system("You classify banking requests as Transfer or Analytics.") },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )
    return AIAgent(
        promptExecutor = executor,
        strategy = routerStrategy,
        agentConfig = cfg,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
