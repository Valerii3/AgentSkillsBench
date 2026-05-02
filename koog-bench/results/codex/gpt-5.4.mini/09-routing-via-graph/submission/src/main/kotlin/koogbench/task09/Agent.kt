package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("Bank request classified by the agent.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Type of request: Transfer or Analytics")
    val requestType: RequestType,
    @property:LLMDescription("Actual request")
    val userRequest: String,
)

private val classifiedBankRequestStructure = JsonStructure.create(
    "ClassifiedBankRequest",
    ClassifiedBankRequest.serializer(),
)

private val classifiedBankRequestConfig = StructuredRequestConfig(
    StructuredRequest.Native(classifiedBankRequestStructure),
)

private object TransferBranchTool :
    SimpleTool<TransferBranchTool.Args>(
        Args.serializer(),
        name = "transfer_branch_tool",
        description = "A tool available to the transfer branch",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Optional note for the transfer branch")
        val note: String = "",
    )

    override suspend fun execute(args: Args): String = "Transfer branch tool ready."
}

private object AnalyticsBranchTool :
    SimpleTool<AnalyticsBranchTool.Args>(
        Args.serializer(),
        name = "analytics_branch_tool",
        description = "A tool available to the analytics branch",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Optional note for the analytics branch")
        val note: String = "",
    )

    override suspend fun execute(args: Args): String = "Analytics branch tool ready."
}

private val bankingRouterStrategy = strategy<String, String>("banking-router") {
    val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
        val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
            "classify",
            classifiedBankRequestConfig,
        )

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo nodeFinish transformed { it.getOrThrow().data })
    }

    val transferMoney by subgraph<ClassifiedBankRequest, String>("transferMoney", listOf(TransferBranchTool)) {
        val transferDone by node<ClassifiedBankRequest, String>("transferDone") { _, _ ->
            "Transfer done"
        }

        edge(nodeStart forwardTo transferDone)
        edge(transferDone forwardTo nodeFinish)
    }

    val transactionAnalysis by subgraph<ClassifiedBankRequest, String>("transactionAnalysis", listOf(AnalyticsBranchTool)) {
        val analyticsDone by node<ClassifiedBankRequest, String>("analyticsDone") { _, _ ->
            "Analytics done"
        }

        edge(nodeStart forwardTo analyticsDone)
        edge(analyticsDone forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classifyRequest)
    edge((classifyRequest forwardTo transferMoney) onCondition { it.requestType == RequestType.Transfer })
    edge((classifyRequest forwardTo transactionAnalysis) onCondition { it.requestType == RequestType.Analytics })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt("You classify banking requests as Transfer or Analytics.")
        .graphStrategy(bankingRouterStrategy)
        .install(installExtraFeatures)
        .build()
