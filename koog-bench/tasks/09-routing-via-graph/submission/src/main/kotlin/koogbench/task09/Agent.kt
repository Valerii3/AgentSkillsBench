package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.Serializable

@Serializable
@LLMDescription("Type of banking request")
enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("Classified banking request")
data class ClassifiedBankRequest(
    @property:LLMDescription("Classified request type")
    val requestType: RequestType,
    @property:LLMDescription("Original user request")
    val userRequest: String,
)

private object TransferBranchTool :
    SimpleTool<TransferBranchTool.Args>(
        Args.serializer(),
        name = "transfer_branch_tool",
        description = "Tool available in transfer branch",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Optional transfer note")
        val note: String = "",
    )

    override suspend fun execute(args: Args): String = "Transfer tool executed"
}

private object AnalyticsBranchTool :
    SimpleTool<AnalyticsBranchTool.Args>(
        Args.serializer(),
        name = "analytics_branch_tool",
        description = "Tool available in analytics branch",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Optional analytics note")
        val note: String = "",
    )

    override suspend fun execute(args: Args): String = "Analytics tool executed"
}

private val classifyStructure = JsonStructure.create(
    "ClassifiedBankRequest",
    ClassifiedBankRequest.serializer(),
)

private val classifyStructuredConfig = StructuredRequestConfig(
    StructuredRequest.Native(classifyStructure),
)

private val bankingRouterStrategy = strategy<String, String>("banking-router") {
    val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
        val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
            "classifyRequestStructured",
            classifyStructuredConfig,
        )

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo nodeFinish transformed { it.getOrThrow().data })
    }

    val transferMoney by subgraph<ClassifiedBankRequest, String>(
        "transferMoney",
        listOf(TransferBranchTool),
    ) {
        val transferResult by node<ClassifiedBankRequest, String>("transferResult") { _, _ ->
            "Transfer done"
        }

        edge(nodeStart forwardTo transferResult)
        edge(transferResult forwardTo nodeFinish)
    }

    val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
        "transactionAnalysis",
        listOf(AnalyticsBranchTool),
    ) {
        val analyticsResult by node<ClassifiedBankRequest, String>("analyticsResult") { _, _ ->
            "Analytics done"
        }

        edge(nodeStart forwardTo analyticsResult)
        edge(analyticsResult forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classifyRequest)
    edge((classifyRequest forwardTo transferMoney) onCondition { it.requestType == RequestType.Transfer })
    edge((classifyRequest forwardTo transactionAnalysis) onCondition { it.requestType == RequestType.Analytics })
    edge(transferMoney forwardTo nodeFinish)
    edge(transactionAnalysis forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        add(TransferBranchTool)
        add(AnalyticsBranchTool)
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt("Classify banking requests as Transfer or Analytics.")
        .toolRegistry(toolRegistry)
        .graphStrategy(bankingRouterStrategy)
        .install(installExtraFeatures)
        .build()
}
