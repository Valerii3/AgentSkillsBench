package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@LLMDescription("Type of the banking request")
enum class RequestType { Transfer, Analytics }

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("Structured classification of a banking request")
data class ClassifiedBankRequest(
    @LLMDescription("Whether the request is a transfer or analytics")
    val requestType: RequestType,
    @LLMDescription("Original user request text")
    val userRequest: String,
)

@Serializable
data class DummyToolArgs(val input: String = "")

class TransferDummyTool : SimpleTool<DummyToolArgs>(
    DummyToolArgs.serializer(),
    "transfer_helper",
    "Tool for transfer-related operations",
) {
    override suspend fun execute(args: DummyToolArgs): String = "Transfer tool ready."
}

class AnalyticsDummyTool : SimpleTool<DummyToolArgs>(
    DummyToolArgs.serializer(),
    "analytics_helper",
    "Tool for analytics-related operations",
) {
    override suspend fun execute(args: DummyToolArgs): String = "Analytics tool ready."
}

private val classifyStructure = JsonStructure.create(
    "ClassifiedBankRequest",
    ClassifiedBankRequest.serializer(),
)

private val classifyStructuredConfig = StructuredRequestConfig(
    StructuredRequest.Native(classifyStructure),
)

private val transferTool = TransferDummyTool()
private val analyticsTool = AnalyticsDummyTool()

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
        listOf(transferTool),
    ) {
        val transferNode by node<ClassifiedBankRequest, String>("transferNode") { _, input ->
            "Transfer done: ${input.userRequest}"
        }
        edge(nodeStart forwardTo transferNode)
        edge(transferNode forwardTo nodeFinish)
    }

    val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
        "transactionAnalysis",
        listOf(analyticsTool),
    ) {
        val analysisNode by node<ClassifiedBankRequest, String>("analysisNode") { _, input ->
            "Analytics done: ${input.userRequest}"
        }
        edge(nodeStart forwardTo analysisNode)
        edge(analysisNode forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classifyRequest)
    edge((classifyRequest forwardTo transferMoney) onCondition { _, output ->
        output.requestType == RequestType.Transfer
    })
    edge((classifyRequest forwardTo transactionAnalysis) onCondition { _, output ->
        output.requestType == RequestType.Analytics
    })
    edge(transferMoney forwardTo nodeFinish)
    edge(transactionAnalysis forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        add(transferTool)
        add(analyticsTool)
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(
            "Classify the user's request as Transfer or Analytics and return structured output. " +
                "Use the appropriate branch output.",
        )
        .toolRegistry(toolRegistry)
        .graphStrategy(bankingRouterStrategy)
        .install(installExtraFeatures)
        .build()
}
